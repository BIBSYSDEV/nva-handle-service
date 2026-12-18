package no.sikt.nva.approvals.persistence;

import static no.sikt.nva.approvals.persistence.ApprovalDao.toDatabaseIdentifier;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.TABLE;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.defaultDynamoClient;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.documentTableSchema;
import static software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional.sortBeginsWith;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.ApprovalRevision;
import no.sikt.nva.approvals.domain.Change;
import no.sikt.nva.approvals.domain.ChangeList;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.unit.nva.identifiers.SortableIdentifier;
import nva.commons.core.Environment;
import nva.commons.core.JacocoGenerated;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.document.EnhancedDocument;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

public class DynamoDbChangeRepository implements ChangeRepository {

  private static final int CHANGE_PAGE_SIZE = 25;

  private final DynamoDbTable<EnhancedDocument> table;

  public DynamoDbChangeRepository(DynamoDbClient client, Environment environment) {
    this.table =
        DynamoDbEnhancedClient.builder()
            .dynamoDbClient(client)
            .build()
            .table(environment.readEnv(TABLE), documentTableSchema());
  }

  @JacocoGenerated
  public static ChangeRepository defaultInstance(Environment environment) {
    return new DynamoDbChangeRepository(defaultDynamoClient(environment), environment);
  }

  @Override
  public ChangeList listChangesByApproval(
      Approval approval, SortableIdentifier after, int pageSize) {
    var request = request(approval.identifier(), pageSize);
    Optional.ofNullable(after)
        .map(identifier -> exclusiveStartKey(approval.identifier(), identifier))
        .ifPresent(request::exclusiveStartKey);
    return sendRequest(approval, request.build(), pageSize);
  }

  @Override
  public Optional<Change> findChange(UUID approvalIdentifier, SortableIdentifier changeIdentifier) {
    var key =
        createChangeKey(
            approvalIdentifier, ApprovalRevisionDao.CHANGE_KEY_PREFIX + changeIdentifier);
    return Optional.ofNullable(table.getItem(key)).map(DynamoDbChangeRepository::toChange);
  }

  @Override
  public Optional<SourceSnapshot> findLatestSnapshot(UUID approvalIdentifier) {
    return findLatestSnapshot(request(approvalIdentifier, CHANGE_PAGE_SIZE).build());
  }

  @Override
  public Optional<SourceSnapshot> findLatestSnapshotConsistently(UUID approvalIdentifier) {
    return findLatestSnapshot(
        request(approvalIdentifier, CHANGE_PAGE_SIZE).consistentRead(true).build());
  }

  @Override
  public Optional<ApprovalRevision> findLatestRevision(UUID approvalIdentifier) {
    return table.query(request(approvalIdentifier, CHANGE_PAGE_SIZE).build()).items().stream()
        .map(EnhancedDocument::toJson)
        .map(ChangeDao::fromJson)
        .filter(ApprovalRevisionDao.class::isInstance)
        .map(ApprovalRevisionDao.class::cast)
        .map(ApprovalRevisionDao::toChange)
        .findFirst();
  }

  private Optional<SourceSnapshot> findLatestSnapshot(QueryEnhancedRequest request) {
    return table.query(request).items().stream()
        .map(EnhancedDocument::toJson)
        .map(ChangeDao::fromJson)
        .filter(SourceSnapshotDao.class::isInstance)
        .map(SourceSnapshotDao.class::cast)
        .map(SourceSnapshotDao::toChange)
        .findFirst();
  }

  private static Change toChange(EnhancedDocument document) {
    return ChangeDao.fromJson(document.toJson()).toChange();
  }

  private Map<String, AttributeValue> exclusiveStartKey(
      UUID approvalIdentifier, SortableIdentifier after) {
    return createChangeKey(approvalIdentifier, ApprovalRevisionDao.CHANGE_KEY_PREFIX + after)
        .primaryKeyMap(table.tableSchema());
  }

  private static QueryEnhancedRequest.Builder request(UUID approvalIdentifier, int pageSize) {
    var changeKeyPrefix =
        createChangeKey(approvalIdentifier, ApprovalRevisionDao.CHANGE_KEY_PREFIX);
    return QueryEnhancedRequest.builder()
        .queryConditional(sortBeginsWith(changeKeyPrefix))
        .scanIndexForward(false)
        .limit(pageSize + 1);
  }

  private static Key createChangeKey(UUID approvalIdentifier, String sortValue) {
    return Key.builder()
        .partitionValue(toDatabaseIdentifier(approvalIdentifier))
        .sortValue(sortValue)
        .build();
  }

  private static boolean hasMore(Page<EnhancedDocument> page) {
    return Objects.nonNull(page.lastEvaluatedKey()) && !page.lastEvaluatedKey().isEmpty();
  }

  private ChangeList sendRequest(Approval approval, QueryEnhancedRequest request, int pageSize) {
    var page = table.query(request).iterator().next();
    var changes =
        page.items().stream()
            .limit(pageSize)
            .map(EnhancedDocument::toJson)
            .map(ChangeDao::fromJson)
            .map(ChangeDao::toChange)
            .toList();
    return new ChangeList(approval, changes, hasMore(page));
  }
}
