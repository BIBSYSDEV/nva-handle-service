package no.sikt.nva.approvals.persistence;

import static java.util.UUID.randomUUID;
import static no.sikt.nva.approvals.domain.ApprovalActivity.CREATE_APPROVAL;
import static no.sikt.nva.approvals.domain.ApprovalActivity.UPDATE_APPROVAL;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.PK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.SK0;
import static no.sikt.nva.approvals.persistence.DynamoDbLocal.dynamoDBLocal;
import static no.sikt.nva.approvals.utils.TestUtils.randomApproval;
import static no.sikt.nva.approvals.utils.TestUtils.randomHandle;
import static no.sikt.nva.approvals.utils.TestUtils.randomRevision;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshot;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.ApprovalRevision;
import no.sikt.nva.approvals.domain.Change;
import no.sikt.nva.approvals.domain.ChangeList;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import nva.commons.core.Environment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

class DynamoDbChangeRepositoryTest {

  private static final Environment ENVIRONMENT = new Environment();
  private static final String TABLE = ENVIRONMENT.readEnv(DynamoDbConstants.TABLE);
  private static final int PAGE_SIZE = 100;
  private static final int SNAPSHOTS_BEYOND_FIRST_QUERY_PAGE = 30;
  private static final String CHANGE_KEY = "Change:%s";
  private static final String TYPE_FIELD = "type";
  private static final long OLDER_SNAPSHOT_AGE_IN_SECONDS = 60;
  private static final long NEWER_SNAPSHOT_AGE_IN_SECONDS = 30;

  private DynamoDbLocal dynamoDbLocal;
  private ApprovalRepository approvalRepository;
  private ChangeRepository changeRepository;

  @BeforeEach
  void setUp() {
    dynamoDbLocal = dynamoDBLocal(TABLE);
    approvalRepository = new DynamoDbApprovalRepository(dynamoDbLocal.client(), ENVIRONMENT);
    changeRepository = new DynamoDbChangeRepository(dynamoDbLocal.client(), ENVIRONMENT);
  }

  @AfterEach
  void tearDown() {
    dynamoDbLocal.cleanTable(TABLE);
  }

  @Test
  void shouldListRevisionsAndSnapshotsOfApprovalAsChanges() {
    var approval = randomApproval(randomHandle());
    saveApproval(approval);
    approvalRepository.save(randomSourceSnapshot(approval.identifier()));

    var changes =
        changeRepository.listChangesByApproval(approval, null, PAGE_SIZE).changes().stream()
            .map(Change::getClass)
            .toList();

    assertThat(changes, containsInAnyOrder(ApprovalRevision.class, SourceSnapshot.class));
  }

  @Test
  void shouldFailWhenChangeItemCannotBeRead() {
    var approval = randomApproval(randomHandle());
    insertChangeItemOfUnknownType(approval.identifier());

    assertThrows(
        IllegalStateException.class,
        () -> changeRepository.listChangesByApproval(approval, null, PAGE_SIZE));
  }

  @Test
  void shouldNotListChangesOfOtherApprovals() {
    var approval = randomApproval(randomHandle());
    saveApproval(approval);
    approvalRepository.save(randomSourceSnapshot());

    var changes = changeRepository.listChangesByApproval(approval, null, PAGE_SIZE).changes();

    assertThat(changes, hasSize(1));
  }

  @Test
  void shouldReturnNoMoreChangesWhenApprovalHasNone() {
    var approval = randomApproval(randomHandle());

    var page = changeRepository.listChangesByApproval(approval, null, PAGE_SIZE);

    assertThat(page.hasMore(), equalTo(false));
  }

  @Test
  void shouldReportMoreChangesWhenPageIsFull() {
    var approval = randomApproval(randomHandle());
    saveApproval(approval);
    approvalRepository.save(randomSourceSnapshot(approval.identifier()));

    var page = changeRepository.listChangesByApproval(approval, null, 1);

    assertThat(page.hasMore(), equalTo(true));
  }

  @Test
  void shouldNotReportMoreChangesWhenApprovalHasExactlyPageSizeChanges() {
    var approval = randomApproval(randomHandle());
    saveApproval(approval);
    approvalRepository.save(randomSourceSnapshot(approval.identifier()));

    var page = changeRepository.listChangesByApproval(approval, null, 2);

    assertThat(page.hasMore(), equalTo(false));
  }

  @Test
  void shouldReturnNoMoreThanPageSizeChanges() {
    var approval = randomApproval(randomHandle());
    saveApproval(approval);
    approvalRepository.save(randomSourceSnapshot(approval.identifier()));

    var page = changeRepository.listChangesByApproval(approval, null, 1);

    assertThat(page.changes(), hasSize(1));
  }

  @Test
  void shouldListEveryChangeExactlyOnceWhenPagingWithNext() {
    var approval = randomApproval(randomHandle());
    saveApproval(approval);
    approvalRepository.save(randomSourceSnapshot(approval.identifier()));
    approvalRepository.save(randomSourceSnapshot(approval.identifier()));

    var identifiers =
        Stream.iterate(
                Optional.of(changeRepository.listChangesByApproval(approval, null, 1)),
                Optional::isPresent,
                page ->
                    page.flatMap(ChangeList::next)
                        .map(after -> changeRepository.listChangesByApproval(approval, after, 1)))
            .flatMap(Optional::stream)
            .flatMap(page -> page.changes().stream())
            .map(Change::identifier)
            .toList();

    assertThat(identifiers, hasSize(3));
    assertThat(Set.copyOf(identifiers), hasSize(3));
  }

  @Test
  void shouldReturnChangeOfApproval() {
    var approval = randomApproval(randomHandle());
    var snapshot = randomSourceSnapshot(approval.identifier());
    saveApproval(approval);
    approvalRepository.save(snapshot);

    var change = changeRepository.findChange(approval.identifier(), snapshot.identifier());

    assertThat(change, equalTo(Optional.of(snapshot)));
  }

  @Test
  void shouldReturnOptionalEmtpyWhenChangeDoesNotExist() {
    var snapshot = randomSourceSnapshot();
    approvalRepository.save(snapshot);

    var change = changeRepository.findChange(randomUUID(), snapshot.identifier());

    assertTrue(change.isEmpty());
  }

  @Test
  void shouldReturnLatestSnapshotOfApprovalWhenNewerRevisionExists() {
    var approval = randomApproval(randomHandle());
    var now = Instant.now();
    var newerSnapshot =
        randomSourceSnapshot(
            approval.identifier(), now.minusSeconds(NEWER_SNAPSHOT_AGE_IN_SECONDS));
    approvalRepository.save(
        randomSourceSnapshot(
            approval.identifier(), now.minusSeconds(OLDER_SNAPSHOT_AGE_IN_SECONDS)));
    approvalRepository.save(newerSnapshot);
    saveApproval(approval);

    var latestSnapshot = changeRepository.findLatestSnapshot(approval.identifier());

    assertThat(latestSnapshot, equalTo(Optional.of(newerSnapshot)));
  }

  @Test
  void shouldReturnLatestSnapshotWhenSeveralRevisionsAreNewer() {
    var approval = randomApproval(randomHandle());
    var snapshot =
        randomSourceSnapshot(
            approval.identifier(), Instant.now().minusSeconds(OLDER_SNAPSHOT_AGE_IN_SECONDS));
    approvalRepository.save(snapshot);
    saveApproval(approval);
    updateApproval(approval);
    updateApproval(approval);

    var latestSnapshot = changeRepository.findLatestSnapshot(approval.identifier());

    assertThat(latestSnapshot, equalTo(Optional.of(snapshot)));
  }

  @Test
  void shouldReturnLatestSnapshotWhenReadConsistently() {
    var approval = randomApproval(randomHandle());
    var snapshot = randomSourceSnapshot(approval.identifier());
    approvalRepository.save(snapshot);
    saveApproval(approval);

    var latestSnapshot = changeRepository.findLatestSnapshotConsistently(approval.identifier());

    assertThat(latestSnapshot, equalTo(Optional.of(snapshot)));
  }

  @Test
  void shouldReturnNoLatestSnapshotWhenApprovalHasNoSnapshot() {
    var approval = randomApproval(randomHandle());
    saveApproval(approval);

    var latestSnapshot = changeRepository.findLatestSnapshot(approval.identifier());

    assertTrue(latestSnapshot.isEmpty());
  }

  @Test
  void shouldReturnLatestRevisionOfApproval() {
    var approval = randomApproval(randomHandle());
    saveApproval(approval);
    var latestRevision = updateApproval(approval);

    assertThat(
        changeRepository.findLatestRevision(approval.identifier()).orElseThrow().identifier(),
        equalTo(latestRevision.identifier()));
  }

  @Test
  void shouldReturnOptionalEmptyWhenApprovalHasNoChanges() {
    assertTrue(changeRepository.findLatestRevision(randomUUID()).isEmpty());
  }

  @Test
  void shouldReturnOptionalEmptyWhenApprovalHasSnapshotButNoRevision() {
    var approvalIdentifier = randomUUID();
    approvalRepository.save(randomSourceSnapshot(approvalIdentifier));

    assertTrue(changeRepository.findLatestRevision(approvalIdentifier).isEmpty());
  }

  @Test
  void shouldReturnLatestRevisionWhenNewerSnapshotsExist() {
    var approval = randomApproval(randomHandle());
    var revision = saveApproval(approval);
    saveSnapshotsNewerThan(approval.identifier(), revision.createdDate());

    assertThat(
        changeRepository.findLatestRevision(approval.identifier()).orElseThrow().identifier(),
        equalTo(revision.identifier()));
  }

  private void saveSnapshotsNewerThan(UUID approvalIdentifier, Instant revisionCreatedDate) {
    Stream.iterate(1, age -> age + 1)
        .limit(SNAPSHOTS_BEYOND_FIRST_QUERY_PAGE)
        .map(age -> randomSourceSnapshot(approvalIdentifier, revisionCreatedDate.plusSeconds(age)))
        .forEach(approvalRepository::save);
  }

  private ApprovalRevision saveApproval(Approval approval) {
    var revision = randomRevision(approval, CREATE_APPROVAL);
    approvalRepository.save(revision);
    return revision;
  }

  private ApprovalRevision updateApproval(Approval approval) {
    var latestRevision =
        approvalRepository.findByApprovalIdentifier(approval.identifier()).orElseThrow().version();
    var revision = randomRevision(approval, UPDATE_APPROVAL);
    approvalRepository.updateApproval(revision, latestRevision);
    return revision;
  }

  private void insertChangeItemOfUnknownType(UUID approvalIdentifier) {
    var item =
        Map.of(
            PK0,
            AttributeValue.fromS(ApprovalDao.toDatabaseIdentifier(approvalIdentifier)),
            SK0,
            AttributeValue.fromS(CHANGE_KEY.formatted(randomString())),
            TYPE_FIELD,
            AttributeValue.fromS(randomString()));
    dynamoDbLocal.client().putItem(PutItemRequest.builder().tableName(TABLE).item(item).build());
  }
}
