package no.sikt.nva.approvals.index;

import static java.util.UUID.randomUUID;
import static no.sikt.nva.approvals.index.SourceViewGenerator.CURRENT_VIEW_VERSION;
import static no.sikt.nva.approvals.utils.TestUtils.randomApproval;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshot;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static no.unit.nva.testutils.RandomDataGenerator.randomUri;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.BasicSourceView;
import no.sikt.nva.approvals.domain.ClinicalTrialView;
import no.sikt.nva.approvals.domain.NotFoundContent;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.domain.SourceView;
import no.sikt.nva.approvals.domain.SourceViewUpdate;
import no.sikt.nva.approvals.domain.StoredSourceView;
import no.sikt.nva.approvals.domain.ViewStatus;
import no.sikt.nva.approvals.index.IndexDocument.Display;
import no.sikt.nva.approvals.persistence.ApprovalRepository;
import no.sikt.nva.approvals.persistence.ChangeRepository;
import no.sikt.nva.approvals.persistence.SourceViewRepository;
import no.unit.nva.identifiers.SortableIdentifier;
import nva.commons.logutils.LogRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IndexingServiceTest {

  private static final String SOURCE_VIEW_FAILURE_METRIC_FILTER_PATTERN =
      "Could not update the source view";
  private static final String UNMAPPED_SOURCE_METRIC_FILTER_PATTERN =
      "No source mapping for approval";
  private static final String SOURCE_VIEW_NOT_REPLACED_TEXT = "was not replaced";
  private static final Instant FAR_FUTURE = Instant.parse("2999-01-01T00:00:00Z");

  private IndexingService indexingService;
  private ChangeRepository changeRepository;
  private ApprovalRepository approvalRepository;
  private IndexDocumentGenerator generator;
  private SearchClient searchClient;
  private SourceViewGenerator sourceViewGenerator;
  private SourceViewRepository sourceViewRepository;

  @BeforeEach
  void setUp() throws SourceViewGeneratorException {
    changeRepository = mock(ChangeRepository.class);
    approvalRepository = mock(ApprovalRepository.class);
    generator = mock(IndexDocumentGenerator.class);
    searchClient = mock(SearchClient.class);
    sourceViewGenerator = mock(SourceViewGenerator.class);
    when(sourceViewGenerator.generate(any(), any())).thenReturn(clinicalTrialView());
    sourceViewRepository = mock(SourceViewRepository.class);
    indexingService =
        new IndexingService(
            changeRepository,
            approvalRepository,
            generator,
            searchClient,
            sourceViewGenerator,
            sourceViewRepository);
  }

  @Test
  void shouldNotReportApprovalAsFailedWhenLatestSnapshotHasNoSourceContent() {
    var snapshot = givenSnapshotWithoutContent();

    var result = indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertEquals(Set.of(), result.failed());
  }

  @Test
  void shouldNotIndexDocumentWhenLatestSnapshotHasNoSourceContent() {
    var snapshot = givenSnapshotWithoutContent();

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(searchClient).delete(Set.of(snapshot.approvalIdentifier()));
    verifyNoMoreInteractions(searchClient);
  }

  @Test
  void shouldDeleteIndexedDocumentWhenLatestSnapshotHasNoSourceContent() {
    var snapshot = givenSnapshotWithoutContent();

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(searchClient).delete(Set.of(snapshot.approvalIdentifier()));
  }

  @Test
  void shouldReportApprovalAsFailedWhenDeletingItsDocumentThrows() {
    var snapshot = givenSnapshotWithoutContent();
    when(searchClient.delete(Set.of(snapshot.approvalIdentifier())))
        .thenThrow(new IllegalStateException());

    var result = indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertEquals(Set.of(snapshot.approvalIdentifier()), result.failed());
  }

  @Test
  void shouldMarkStoredSourceViewRemovedWhenLatestSnapshotHasNoSourceContent() {
    var snapshot = givenSnapshotWithoutContent();
    var storedView = storedFromOlderSnapshot(snapshot, CURRENT_VIEW_VERSION);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedView));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(sourceViewRepository)
        .markRemoved(
            new SourceViewUpdate(
                snapshot.approvalIdentifier(),
                snapshot.identifier(),
                CURRENT_VIEW_VERSION,
                storedView.view()));
  }

  @Test
  void shouldReportApprovalAsFailedWhenSourceViewCanNotBeMarkedRemoved() {
    var snapshot = givenSnapshotWithoutContent();
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenThrow(new IllegalStateException());

    var result = indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertEquals(Set.of(snapshot.approvalIdentifier()), result.failed());
  }

  @Test
  void shouldReportApprovalAsFailedWhenNewerSourceViewRejectsTheRemoval() {
    var snapshot = givenSnapshotWithoutContent();
    givenRejectedRemoval(snapshot);

    var result = indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertEquals(Set.of(snapshot.approvalIdentifier()), result.failed());
  }

  @Test
  void shouldLogWhenNewerSourceViewRejectsTheRemoval() {
    var logRecorder = LogRecorder.forClass(IndexingService.class);
    var snapshot = givenSnapshotWithoutContent();
    givenRejectedRemoval(snapshot);

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertThat(logRecorder.asString(), containsString(SOURCE_VIEW_NOT_REPLACED_TEXT));
  }

  @Test
  void shouldNotMarkSourceViewRemovedWhenStoredViewCanNotBeRead() {
    var snapshot = givenSnapshotWithoutContent();
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION, null)));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(sourceViewRepository).find(snapshot.approvalIdentifier());
    verifyNoMoreInteractions(sourceViewRepository);
  }

  @Test
  void shouldNotMarkSourceViewRemovedWhenApprovalHasNoStoredView() {
    var snapshot = givenSnapshotWithoutContent();
    when(sourceViewRepository.find(snapshot.approvalIdentifier())).thenReturn(Optional.empty());

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(sourceViewRepository).find(snapshot.approvalIdentifier());
    verifyNoMoreInteractions(sourceViewRepository);
  }

  @Test
  void shouldSaveSourceViewOfSnapshotWhenNoneIsStored() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    var view = givenGeneratedView(snapshot);

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verifySavedView(snapshot, view);
  }

  @Test
  void shouldRebuildSourceViewThatCanNotBeReadEvenWhenSnapshotAndViewVersionAreUnchanged()
      throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    var view = givenGeneratedView(snapshot);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION, null)));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verifySavedView(snapshot, view);
  }

  @Test
  void shouldNotRebuildSourceViewWhenStoredViewVersionIsNewer() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(
            Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION + 1, clinicalTrialView())));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verifyNoInteractions(sourceViewGenerator);
  }

  @Test
  void shouldNotRebuildSourceViewWhenSnapshotAndViewVersionAreUnchanged() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(
            Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION, clinicalTrialView())));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verifyNoInteractions(sourceViewGenerator);
  }

  @Test
  void shouldRebuildFallbackViewWhenSourceNowHasMapping() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    var view = givenGeneratedView(snapshot);
    when(sourceViewGenerator.hasMapping(eq(snapshot), any())).thenReturn(true);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION, fallbackView())));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verifySavedView(snapshot, view);
  }

  @Test
  void shouldNotRebuildFallbackViewWithNewerVersionEvenWhenSourceNowHasMapping() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewGenerator.hasMapping(eq(snapshot), any())).thenReturn(true);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(
            Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION + 1, fallbackView())));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(sourceViewGenerator, never()).generate(any(), any());
  }

  @Test
  void shouldNotRebuildFallbackViewWhileSourceHasNoMapping() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION, fallbackView())));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(sourceViewGenerator, never()).generate(any(), any());
  }

  @Test
  void shouldNotRebuildSourceViewWithNewerVersionEvenWhenItCanNotBeRead() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION + 1, null)));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(sourceViewGenerator, never()).generate(any(), any());
  }

  @Test
  void shouldRebuildSourceViewWhenStoredViewVersionIsOlder() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    var view = givenGeneratedView(snapshot);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(
            Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION - 1, clinicalTrialView())));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verifySavedView(snapshot, view);
  }

  @Test
  void shouldNotRebuildSourceViewWhenStoredViewIsFromNewerSnapshot() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedFromSnapshotAt(snapshot, FAR_FUTURE, CURRENT_VIEW_VERSION)));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(sourceViewGenerator, never()).generate(any(), any());
  }

  @Test
  void shouldLogWhenStoredSourceViewIsNotReplaced() throws Exception {
    var logRecorder = LogRecorder.forClass(IndexingService.class);
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewRepository.save(any())).thenReturn(false);

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertThat(logRecorder.asString(), containsString(SOURCE_VIEW_NOT_REPLACED_TEXT));
  }

  @Test
  void shouldRebuildSourceViewWhenStoredViewIsFromOlderSnapshot() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    var view = givenGeneratedView(snapshot);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedFromOlderSnapshot(snapshot, CURRENT_VIEW_VERSION)));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verifySavedView(snapshot, view);
  }

  @Test
  void shouldRebuildSourceViewFromNewerSnapshotEvenWhenStoredViewVersionIsHigher()
      throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    var view = givenGeneratedView(snapshot);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedFromOlderSnapshot(snapshot, CURRENT_VIEW_VERSION + 1)));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verifySavedView(snapshot, view);
  }

  @Test
  void shouldReportApprovalAsFailedWhenSourceViewCannotBeSaved() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    when(searchClient.index(anyCollection())).thenReturn(Set.of(snapshot.approvalIdentifier()));
    when(sourceViewRepository.save(any())).thenThrow(new IllegalStateException());

    assertEquals(
        Set.of(snapshot.approvalIdentifier()),
        indexingService.index(List.of(snapshot.approvalIdentifier())).failed());
  }

  @Test
  void shouldLogTextMatchedByUnmappedSourceMetricFilterWhenBasicViewIsCreated() throws Exception {
    var logRecorder = LogRecorder.forClass(IndexingService.class);
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewGenerator.generate(eq(snapshot), any())).thenReturn(fallbackView());
    when(sourceViewRepository.save(any())).thenReturn(true);

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertThat(logRecorder.asString(), containsString(UNMAPPED_SOURCE_METRIC_FILTER_PATTERN));
  }

  @Test
  void shouldNotLogTextMatchedByUnmappedSourceMetricFilterWhenMappedViewIsSaved() throws Exception {
    var logRecorder = LogRecorder.forClass(IndexingService.class);
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewGenerator.generate(eq(snapshot), any())).thenReturn(clinicalTrialView());
    when(sourceViewRepository.save(any())).thenReturn(true);

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertThat(logRecorder.asString(), not(containsString(UNMAPPED_SOURCE_METRIC_FILTER_PATTERN)));
  }

  @Test
  void shouldNotLogTextMatchedByUnmappedSourceMetricFilterWhenBasicViewIsUnchanged()
      throws Exception {
    var logRecorder = LogRecorder.forClass(IndexingService.class);
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewGenerator.generate(eq(snapshot), any())).thenReturn(fallbackView());
    when(sourceViewRepository.save(any())).thenReturn(true);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedSourceView(snapshot, CURRENT_VIEW_VERSION, fallbackView())));

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(sourceViewGenerator, never()).generate(any(), any());
    assertThat(logRecorder.asString(), not(containsString(UNMAPPED_SOURCE_METRIC_FILTER_PATTERN)));
  }

  @Test
  void shouldNotLogTextMatchedByUnmappedSourceMetricFilterWhenBasicViewIsNotSaved()
      throws Exception {
    var logRecorder = LogRecorder.forClass(IndexingService.class);
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewGenerator.generate(eq(snapshot), any())).thenReturn(fallbackView());
    when(sourceViewRepository.save(any())).thenReturn(false);

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertThat(logRecorder.asString(), not(containsString(UNMAPPED_SOURCE_METRIC_FILTER_PATTERN)));
  }

  @Test
  void shouldLogTextMatchedBySourceViewFailureMetricFilter() throws Exception {
    var logRecorder = LogRecorder.forClass(IndexingService.class);
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewGenerator.generate(eq(snapshot), any()))
        .thenThrow(SourceViewGeneratorException.class);

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    assertThat(logRecorder.asString(), containsString(SOURCE_VIEW_FAILURE_METRIC_FILTER_PATTERN));
  }

  @Test
  void shouldIndexApprovalWhenSourceViewCannotBeCreated() throws Exception {
    var snapshot = givenSnapshotWithIndexDocument();
    when(sourceViewGenerator.generate(eq(snapshot), any()))
        .thenThrow(SourceViewGeneratorException.class);

    indexingService.index(List.of(snapshot.approvalIdentifier()));

    verify(searchClient).index(anyCollection());
    verify(sourceViewRepository, never()).save(any());
  }

  @Test
  void shouldSaveSourceViewWhenIndexDocumentCannotBeCreated() throws Exception {
    var approvalIdentifier = randomUUID();
    var snapshot = randomSourceSnapshot(approvalIdentifier);
    var approval = givenStoredApproval(approvalIdentifier, snapshot);
    when(generator.generate(snapshot, approval)).thenThrow(IndexDocumentGeneratorException.class);

    indexingService.index(List.of(approvalIdentifier));

    verify(sourceViewRepository).save(any());
  }

  @Test
  void shouldIndexEveryGeneratedDocumentInOneRequest() throws IndexDocumentGeneratorException {
    var first = indexDocument();
    var second = indexDocument();

    indexingService.index(List.of(first.identifier(), second.identifier()));

    verify(searchClient).index(List.of(first, second));
  }

  @Test
  void shouldReportApprovalWithoutSnapshotAsFailed() {
    var approvalIdentifier = randomUUID();

    assertEquals(
        Set.of(approvalIdentifier), indexingService.index(List.of(approvalIdentifier)).failed());
  }

  @Test
  void shouldReportApprovalThatDoesNotExistAsFailed() {
    var approvalIdentifier = randomUUID();
    when(changeRepository.findLatestSnapshot(approvalIdentifier))
        .thenReturn(Optional.of(randomSourceSnapshot(approvalIdentifier)));

    assertEquals(
        Set.of(approvalIdentifier), indexingService.index(List.of(approvalIdentifier)).failed());
  }

  @Test
  void shouldReportApprovalAsFailedWhenDocumentGenerationFails()
      throws IndexDocumentGeneratorException {
    var approvalIdentifier = randomUUID();
    var snapshot = randomSourceSnapshot(approvalIdentifier);
    var approval = givenStoredApproval(approvalIdentifier, snapshot);
    when(generator.generate(snapshot, approval)).thenThrow(IndexDocumentGeneratorException.class);

    assertEquals(
        Set.of(approvalIdentifier), indexingService.index(List.of(approvalIdentifier)).failed());
  }

  @Test
  void shouldIndexRemainingApprovalsWhenOneOfThemHasNoSnapshot()
      throws IndexDocumentGeneratorException {
    var failingIdentifier = randomUUID();
    var document = indexDocument();

    indexingService.index(List.of(failingIdentifier, document.identifier()));

    verify(searchClient).index(List.of(document));
  }

  @Test
  void shouldNotSendRequestWhenNoDocumentCouldBeGenerated() {
    indexingService.index(List.of(randomUUID()));

    verifyNoInteractions(searchClient);
  }

  @Test
  void shouldReportDocumentRejectedByIndexAsFailed() throws IndexDocumentGeneratorException {
    var document = indexDocument();
    when(searchClient.index(List.of(document))).thenReturn(Set.of());

    assertEquals(
        Set.of(document.identifier()),
        indexingService.index(List.of(document.identifier())).failed());
  }

  @Test
  void shouldReportGeneratedAndAcceptedDocumentAsIndexed() throws IndexDocumentGeneratorException {
    var document = indexDocument();
    when(searchClient.index(List.of(document))).thenReturn(Set.of(document.identifier()));

    assertEquals(
        Set.of(document.identifier()),
        indexingService.index(List.of(document.identifier())).indexed());
  }

  @Test
  void shouldReportApprovalAsFailedWhenRepositoryThrows() {
    var approvalIdentifier = randomUUID();
    when(changeRepository.findLatestSnapshot(approvalIdentifier))
        .thenThrow(new IllegalStateException());

    assertEquals(
        Set.of(approvalIdentifier), indexingService.index(List.of(approvalIdentifier)).failed());
  }

  @Test
  void shouldPropagateExceptionWhenIndexRequestFails() throws IndexDocumentGeneratorException {
    var document = indexDocument();
    when(searchClient.index(List.of(document)))
        .thenThrow(new SearchClientException(randomString(), new IOException()));

    assertThrows(
        SearchClientException.class, () -> indexingService.index(List.of(document.identifier())));
  }

  private SourceView givenGeneratedView(SourceSnapshot snapshot)
      throws SourceViewGeneratorException {
    var view = clinicalTrialView();
    when(sourceViewGenerator.generate(eq(snapshot), any())).thenReturn(view);
    return view;
  }

  private void verifySavedView(SourceSnapshot snapshot, SourceView view) {
    verify(sourceViewRepository)
        .save(
            new SourceViewUpdate(
                snapshot.approvalIdentifier(), snapshot.identifier(), CURRENT_VIEW_VERSION, view));
  }

  private void givenRejectedRemoval(SourceSnapshot snapshot) {
    var storedView = storedFromOlderSnapshot(snapshot, CURRENT_VIEW_VERSION);
    when(sourceViewRepository.find(snapshot.approvalIdentifier()))
        .thenReturn(Optional.of(storedView));
    when(sourceViewRepository.markRemoved(
            new SourceViewUpdate(
                snapshot.approvalIdentifier(),
                snapshot.identifier(),
                CURRENT_VIEW_VERSION,
                storedView.view())))
        .thenReturn(false);
  }

  private SourceSnapshot givenSnapshotWithoutContent() {
    var approvalIdentifier = randomUUID();
    var snapshot = withoutContent(randomSourceSnapshot(approvalIdentifier));
    when(changeRepository.findLatestSnapshot(approvalIdentifier)).thenReturn(Optional.of(snapshot));
    when(searchClient.delete(Set.of(approvalIdentifier))).thenReturn(Set.of(approvalIdentifier));
    return snapshot;
  }

  private static SourceSnapshot withoutContent(SourceSnapshot snapshot) {
    return new SourceSnapshot(
        snapshot.identifier(),
        snapshot.approvalIdentifier(),
        snapshot.agent(),
        snapshot.activity(),
        snapshot.source(),
        new NotFoundContent(),
        snapshot.createdDate());
  }

  private SourceSnapshot givenSnapshotWithIndexDocument() throws IndexDocumentGeneratorException {
    var approvalIdentifier = randomUUID();
    var snapshot = randomSourceSnapshot(approvalIdentifier);
    var approval = givenStoredApproval(approvalIdentifier, snapshot);
    when(generator.generate(snapshot, approval)).thenReturn(indexDocument(approvalIdentifier));
    return snapshot;
  }

  private static BasicSourceView fallbackView() {
    return new BasicSourceView(randomString(), randomString());
  }

  private static StoredSourceView storedSourceView(
      SourceSnapshot snapshot, int viewVersion, SourceView view) {
    return new StoredSourceView(
        snapshot.approvalIdentifier(),
        snapshot.identifier(),
        viewVersion,
        view,
        ViewStatus.LIVE,
        null,
        null);
  }

  private static StoredSourceView storedFromOlderSnapshot(
      SourceSnapshot snapshot, int viewVersion) {
    return storedFromSnapshotAt(snapshot, Instant.EPOCH, viewVersion);
  }

  private static StoredSourceView storedFromSnapshotAt(
      SourceSnapshot snapshot, Instant snapshotTime, int viewVersion) {
    return new StoredSourceView(
        snapshot.approvalIdentifier(),
        SortableIdentifier.create(snapshotTime, randomUUID()),
        viewVersion,
        clinicalTrialView(),
        ViewStatus.LIVE,
        null,
        null);
  }

  private static ClinicalTrialView clinicalTrialView() {
    return new ClinicalTrialView(
        randomString(), randomString(), null, null, List.of(), List.of(), List.of(), null, null);
  }

  private IndexDocument indexDocument() throws IndexDocumentGeneratorException {
    var approvalIdentifier = randomUUID();
    var snapshot = randomSourceSnapshot(approvalIdentifier);
    var approval = givenStoredApproval(approvalIdentifier, snapshot);
    var document = indexDocument(approvalIdentifier);
    when(generator.generate(snapshot, approval)).thenReturn(document);
    return document;
  }

  private Approval givenStoredApproval(UUID approvalIdentifier, SourceSnapshot snapshot) {
    var approval = randomApproval(approvalIdentifier, randomUri());
    when(changeRepository.findLatestSnapshot(approvalIdentifier)).thenReturn(Optional.of(snapshot));
    when(approvalRepository.findByApprovalIdentifier(approvalIdentifier))
        .thenReturn(Optional.of(approval));
    return approval;
  }

  private static IndexDocument indexDocument(UUID approvalIdentifier) {
    return new IndexDocument(
        approvalIdentifier,
        randomString(),
        randomString(),
        Set.of(),
        Set.of(),
        Set.of(),
        new Display(approvalIdentifier, randomString(), randomString(), Set.of()),
        Set.of());
  }
}
