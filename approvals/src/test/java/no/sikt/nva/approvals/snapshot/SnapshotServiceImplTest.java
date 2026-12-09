package no.sikt.nva.approvals.snapshot;

import static no.sikt.nva.approvals.utils.TestUtils.randomSourceChange;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshot;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshotWithContent;
import static no.sikt.nva.approvals.utils.TestUtils.randomTimestamp;
import static no.unit.nva.testutils.RandomDataGenerator.randomInteger;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static no.unit.nva.testutils.RandomDataGenerator.randomUri;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import no.sikt.nva.approvals.domain.ApprovalModifiedException;
import no.sikt.nva.approvals.domain.Content;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.NotFoundContent;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.persistence.ChangeRepository;
import no.sikt.nva.approvals.persistence.SnapshotRepository;
import no.sikt.nva.approvals.persistence.SnapshotState;
import no.sikt.nva.approvals.source.SourceClient;
import no.sikt.nva.approvals.source.SourceClientException;
import no.sikt.nva.approvals.source.SourceResponse;
import no.unit.nva.identifiers.SortableIdentifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SnapshotServiceImplTest {

  private static final int MAX_ATTEMPTS = 3;

  private SnapshotRepository snapshotRepository;
  private ChangeRepository changeRepository;
  private SourceClient sourceClient;
  private SnapshotService snapshotService;

  @BeforeEach
  void setUp() {
    snapshotRepository = mock(SnapshotRepository.class);
    changeRepository = mock(ChangeRepository.class);
    sourceClient = mock(SourceClient.class);
    snapshotService = new SnapshotServiceImpl(snapshotRepository, changeRepository, sourceClient);
  }

  @Test
  void shouldSaveSnapshotWithContentOfSourceFetchedForCustomer() throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    var sourceResponse = new SourceResponse(randomString(), randomString());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.of(sourceResponse));

    snapshotService.createSnapshot(sourceChange);

    var saved = savedSnapshot();
    var content = FetchedContent.create(sourceResponse.contentType(), sourceResponse.body());
    assertThat(saved, equalTo(expectedSnapshot(sourceChange, content, saved)));
  }

  @Test
  void shouldNotSaveSnapshotWhenContentHashIsUnchangedSinceLatestSnapshot()
      throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    var content = FetchedContent.create(randomString(), randomString());
    var latestSnapshot = SourceSnapshot.create(sourceChange, content, randomTimestamp());
    var sourceResponse = new SourceResponse(randomString(), content.body());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.of(sourceResponse));
    when(changeRepository.findLatestSnapshot(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(latestSnapshot));

    snapshotService.createSnapshot(sourceChange);

    verifyNoSnapshotSaved();
  }

  @Test
  void shouldSaveSnapshotWhenContentHashHasChangedSinceLatestSnapshot()
      throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    var sourceResponse = new SourceResponse(randomString(), randomString());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.of(sourceResponse));
    when(changeRepository.findLatestSnapshot(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(randomSourceSnapshot(sourceChange.approvalIdentifier())));

    snapshotService.createSnapshot(sourceChange);

    var saved = savedSnapshot();
    var content = FetchedContent.create(sourceResponse.contentType(), sourceResponse.body());
    assertThat(saved, equalTo(expectedSnapshot(sourceChange, content, saved)));
  }

  @Test
  void shouldSaveSnapshotWithoutContentWhenSourceIsNotFound() throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.empty());

    snapshotService.createSnapshot(sourceChange);

    var saved = savedSnapshot();
    assertThat(saved, equalTo(expectedSnapshot(sourceChange, new NotFoundContent(), saved)));
  }

  @Test
  void shouldSaveSnapshotWithoutContentWhenSourceOfFetchedSnapshotIsNotFound()
      throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    var content = FetchedContent.create(randomString(), randomString());
    givenLatestSnapshotIsNotFoundAgain(sourceChange, content);

    snapshotService.createSnapshot(sourceChange);

    assertThat(savedSnapshot().content(), equalTo(new NotFoundContent()));
  }

  @Test
  void shouldSaveSnapshotWithoutContentWhenStoredSnapshotHasNoContentHash()
      throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    var content = new FetchedContent(randomString(), randomString(), null);
    givenLatestSnapshotIsNotFoundAgain(sourceChange, content);

    snapshotService.createSnapshot(sourceChange);

    assertThat(savedSnapshot().content(), equalTo(new NotFoundContent()));
  }

  @Test
  void shouldNotSaveSnapshotWhenSourceIsStillNotFoundSinceLatestSnapshot()
      throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    var latestSnapshot =
        SourceSnapshot.create(sourceChange, new NotFoundContent(), randomTimestamp());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.empty());
    when(changeRepository.findLatestSnapshot(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(latestSnapshot));

    snapshotService.createSnapshot(sourceChange);

    verifyNoSnapshotSaved();
  }

  private void givenLatestSnapshotIsNotFoundAgain(
      CreateSnapshotRequest sourceChange, FetchedContent storedContent)
      throws SourceClientException {
    var latestSnapshot = SourceSnapshot.create(sourceChange, storedContent, randomTimestamp());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.empty());
    when(changeRepository.findLatestSnapshot(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(latestSnapshot));
  }

  @Test
  void shouldSaveSnapshotWhenSourceChangedSinceLatestSnapshotWithoutContent()
      throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.empty());
    when(changeRepository.findLatestSnapshot(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(randomSourceSnapshotWithContent(new NotFoundContent())));

    snapshotService.createSnapshot(sourceChange);

    assertThat(savedSnapshot().source(), equalTo(sourceChange.source()));
  }

  @Test
  void shouldNotSaveSnapshotWhenSourceCannotBeFetched() throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    when(sourceClient.fetchSource(any(), any()))
        .thenThrow(new SourceClientException(randomString()));

    assertThrows(SourceClientException.class, () -> snapshotService.createSnapshot(sourceChange));

    verifyNoSnapshotSaved();
  }

  @Test
  void shouldNotSaveSnapshotWhenSourceIsNoLongerTheSourceOfApproval() throws SourceClientException {
    var sourceChange = randomSourceChange();
    when(snapshotRepository.findSnapshotStateConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(new SnapshotState(randomUri(), null, null)));

    snapshotService.createSnapshot(sourceChange);

    verifyNoSnapshotSaved();
    verifyNoInteractions(sourceClient);
  }

  @Test
  void shouldNotSaveSnapshotWhenApprovalIsNotFound() throws SourceClientException {
    var sourceChange = randomSourceChange();
    when(snapshotRepository.findSnapshotStateConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.empty());

    snapshotService.createSnapshot(sourceChange);

    verifyNoSnapshotSaved();
    verifyNoInteractions(sourceClient);
  }

  @Test
  void shouldSaveSnapshotWithStateReadFromApproval() throws SourceClientException {
    var sourceChange = randomSourceChange();
    var state =
        new SnapshotState(sourceChange.source(), SortableIdentifier.next(), randomVersion());
    when(snapshotRepository.findSnapshotStateConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(state));
    sourceReturnsRandomContent(sourceChange);

    snapshotService.createSnapshot(sourceChange);

    verify(snapshotRepository).save(any(SourceSnapshot.class), eq(state));
  }

  @Test
  void shouldFetchSourceAgainAndSkipSnapshotWhenSameContentWasSavedWhileRetrying()
      throws SourceClientException {
    var sourceChange = randomSourceChange();
    var staleResponse = new SourceResponse(randomString(), randomString());
    var newerResponse = new SourceResponse(randomString(), randomString());
    var newerContent = FetchedContent.create(newerResponse.contentType(), newerResponse.body());
    var firstState = new SnapshotState(sourceChange.source(), null, null);
    var secondState = new SnapshotState(sourceChange.source(), null, randomVersion());
    when(snapshotRepository.findSnapshotStateConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(firstState), Optional.of(secondState));
    when(sourceClient.fetchSource(any(), any()))
        .thenReturn(Optional.of(staleResponse), Optional.of(newerResponse));
    when(changeRepository.findLatestSnapshot(sourceChange.approvalIdentifier()))
        .thenReturn(
            Optional.empty(),
            Optional.of(SourceSnapshot.create(sourceChange, newerContent, randomTimestamp())));
    doThrow(new ApprovalModifiedException(sourceChange.approvalIdentifier()))
        .when(snapshotRepository)
        .save(any(), eq(firstState));

    snapshotService.createSnapshot(sourceChange);

    verify(sourceClient, times(2)).fetchSource(any(), any());
    verify(snapshotRepository, never()).save(any(), eq(secondState));
  }

  @Test
  void shouldStopRetryingWhenSourceIsReplacedWhileSavingSnapshot() throws SourceClientException {
    var sourceChange = randomSourceChange();
    when(snapshotRepository.findSnapshotStateConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(
            Optional.of(new SnapshotState(sourceChange.source(), null, null)),
            Optional.of(new SnapshotState(randomUri(), null, null)));
    sourceReturnsRandomContent(sourceChange);
    doThrow(new ApprovalModifiedException(sourceChange.approvalIdentifier()))
        .when(snapshotRepository)
        .save(any(), any());

    snapshotService.createSnapshot(sourceChange);

    verify(snapshotRepository, times(1)).save(any(), any());
  }

  @Test
  void shouldThrowWhenApprovalIsModifiedOnEveryAttempt() throws SourceClientException {
    var sourceChange = sourceChangeOfCurrentSource();
    sourceReturnsRandomContent(sourceChange);
    doThrow(new ApprovalModifiedException(sourceChange.approvalIdentifier()))
        .when(snapshotRepository)
        .save(any(), any());

    assertThrows(
        ApprovalModifiedException.class, () -> snapshotService.createSnapshot(sourceChange));

    verify(snapshotRepository, times(MAX_ATTEMPTS)).save(any(), any());
  }

  private CreateSnapshotRequest sourceChangeOfCurrentSource() {
    var sourceChange = randomSourceChange();
    when(snapshotRepository.findSnapshotStateConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(new SnapshotState(sourceChange.source(), null, null)));
    return sourceChange;
  }

  private void sourceReturnsRandomContent(CreateSnapshotRequest sourceChange)
      throws SourceClientException {
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.of(new SourceResponse(randomString(), randomString())));
  }

  private static Long randomVersion() {
    return randomInteger().longValue();
  }

  private void verifyNoSnapshotSaved() {
    verify(snapshotRepository, never()).save(any(), any());
  }

  private SourceSnapshot savedSnapshot() {
    var captor = ArgumentCaptor.forClass(SourceSnapshot.class);
    verify(snapshotRepository).save(captor.capture(), any());
    return captor.getValue();
  }

  private static SourceSnapshot expectedSnapshot(
      CreateSnapshotRequest sourceChange, Content content, SourceSnapshot saved) {
    return new SourceSnapshot(
        saved.identifier(),
        sourceChange.approvalIdentifier(),
        sourceChange.agent(),
        sourceChange.trigger(),
        sourceChange.source(),
        content,
        saved.createdDate());
  }
}
