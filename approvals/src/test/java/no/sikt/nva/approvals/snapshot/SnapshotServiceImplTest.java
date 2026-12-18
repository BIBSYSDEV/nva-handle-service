package no.sikt.nva.approvals.snapshot;

import static no.sikt.nva.approvals.utils.TestUtils.randomSourceChange;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshot;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshotWithContent;
import static no.sikt.nva.approvals.utils.TestUtils.randomTimestamp;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.NotFoundContent;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.persistence.ApprovalRepository;
import no.sikt.nva.approvals.persistence.ChangeRepository;
import no.sikt.nva.approvals.source.SourceClient;
import no.sikt.nva.approvals.source.SourceClientException;
import no.sikt.nva.approvals.source.SourceResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SnapshotServiceImplTest {

  private ApprovalRepository approvalRepository;
  private ChangeRepository changeRepository;
  private SourceClient sourceClient;
  private SnapshotService snapshotService;

  @BeforeEach
  void setUp() {
    approvalRepository = mock(ApprovalRepository.class);
    changeRepository = mock(ChangeRepository.class);
    sourceClient = mock(SourceClient.class);
    snapshotService = new SnapshotServiceImpl(approvalRepository, changeRepository, sourceClient);
  }

  @Test
  void shouldSaveSnapshotWithContentOfSourceFetchedForCustomer() throws SourceClientException {
    var sourceChange = randomSourceChange();
    var sourceResponse = new SourceResponse(randomString(), randomString());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.of(sourceResponse));

    snapshotService.createSnapshot(sourceChange);

    var saved = savedSnapshot();
    var content = FetchedContent.create(sourceResponse.contentType(), sourceResponse.body());
    assertThat(saved, equalTo(SourceSnapshot.create(sourceChange, content, saved.createdDate())));
  }

  @Test
  void shouldNotSaveSnapshotWhenContentHashIsUnchangedSinceLatestSnapshot()
      throws SourceClientException {
    var sourceChange = randomSourceChange();
    var content = FetchedContent.create(randomString(), randomString());
    var latestSnapshot = SourceSnapshot.create(sourceChange, content, randomTimestamp());
    var sourceResponse = new SourceResponse(randomString(), content.body());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.of(sourceResponse));
    when(changeRepository.findLatestSnapshotConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(latestSnapshot));

    snapshotService.createSnapshot(sourceChange);

    verifyNoInteractions(approvalRepository);
  }

  @Test
  void shouldSaveSnapshotWhenContentHashHasChangedSinceLatestSnapshot()
      throws SourceClientException {
    var sourceChange = randomSourceChange();
    var sourceResponse = new SourceResponse(randomString(), randomString());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.of(sourceResponse));
    when(changeRepository.findLatestSnapshotConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(randomSourceSnapshot(sourceChange.approvalIdentifier())));

    snapshotService.createSnapshot(sourceChange);

    var saved = savedSnapshot();
    var content = FetchedContent.create(sourceResponse.contentType(), sourceResponse.body());
    assertThat(saved, equalTo(SourceSnapshot.create(sourceChange, content, saved.createdDate())));
  }

  @Test
  void shouldSaveSnapshotWithoutContentWhenSourceIsNotFound() throws SourceClientException {
    var sourceChange = randomSourceChange();
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.empty());

    snapshotService.createSnapshot(sourceChange);

    var saved = savedSnapshot();
    assertThat(
        saved,
        equalTo(SourceSnapshot.create(sourceChange, new NotFoundContent(), saved.createdDate())));
  }

  @Test
  void shouldSaveSnapshotWithoutContentWhenSourceOfFetchedSnapshotIsNotFound()
      throws SourceClientException {
    var sourceChange = randomSourceChange();
    var content = FetchedContent.create(randomString(), randomString());
    givenLatestSnapshotIsNotFoundAgain(sourceChange, content);

    snapshotService.createSnapshot(sourceChange);

    assertThat(savedSnapshot().content(), equalTo(new NotFoundContent()));
  }

  @Test
  void shouldSaveSnapshotWithoutContentWhenStoredSnapshotHasNoContentHash()
      throws SourceClientException {
    var sourceChange = randomSourceChange();
    var content = new FetchedContent(randomString(), randomString(), null);
    givenLatestSnapshotIsNotFoundAgain(sourceChange, content);

    snapshotService.createSnapshot(sourceChange);

    assertThat(savedSnapshot().content(), equalTo(new NotFoundContent()));
  }

  @Test
  void shouldNotSaveSnapshotWhenSourceIsStillNotFoundSinceLatestSnapshot()
      throws SourceClientException {
    var sourceChange = randomSourceChange();
    var latestSnapshot =
        SourceSnapshot.create(sourceChange, new NotFoundContent(), randomTimestamp());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.empty());
    when(changeRepository.findLatestSnapshotConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(latestSnapshot));

    snapshotService.createSnapshot(sourceChange);

    verifyNoInteractions(approvalRepository);
  }

  private void givenLatestSnapshotIsNotFoundAgain(
      CreateSnapshotRequest sourceChange, FetchedContent storedContent)
      throws SourceClientException {
    var latestSnapshot = SourceSnapshot.create(sourceChange, storedContent, randomTimestamp());
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.empty());
    when(changeRepository.findLatestSnapshotConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(latestSnapshot));
  }

  @Test
  void shouldSaveSnapshotWhenSourceChangedSinceLatestSnapshotWithoutContent()
      throws SourceClientException {
    var sourceChange = randomSourceChange();
    when(sourceClient.fetchSource(sourceChange.source(), sourceChange.agent().customerIdentifier()))
        .thenReturn(Optional.empty());
    when(changeRepository.findLatestSnapshotConsistently(sourceChange.approvalIdentifier()))
        .thenReturn(Optional.of(randomSourceSnapshotWithContent(new NotFoundContent())));

    snapshotService.createSnapshot(sourceChange);

    assertThat(savedSnapshot().source(), equalTo(sourceChange.source()));
  }

  @Test
  void shouldNotSaveSnapshotWhenSourceCannotBeFetched() throws SourceClientException {
    var sourceChange = randomSourceChange();
    when(sourceClient.fetchSource(any(), any()))
        .thenThrow(new SourceClientException(randomString()));

    assertThrows(SourceClientException.class, () -> snapshotService.createSnapshot(sourceChange));

    verify(approvalRepository, never()).save(any(SourceSnapshot.class));
  }

  private SourceSnapshot savedSnapshot() {
    var captor = ArgumentCaptor.forClass(SourceSnapshot.class);
    verify(approvalRepository).save(captor.capture());
    return captor.getValue();
  }
}
