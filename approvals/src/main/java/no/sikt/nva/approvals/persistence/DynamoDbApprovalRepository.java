package no.sikt.nva.approvals.persistence;

import static no.sikt.nva.approvals.persistence.ApprovalDao.toDatabaseIdentifier;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.GSI1;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.GSI2;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.PK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.SK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.TABLE;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.defaultDynamoClient;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.documentTableSchema;
import static no.sikt.nva.approvals.persistence.LatestRevisionCondition.conditionalPut;
import static no.sikt.nva.approvals.persistence.LatestRevisionCondition.toModifiedExceptionIfConditionFailed;
import static nva.commons.core.attempt.Try.attempt;
import static software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional.keyEqualTo;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.ApprovalRevision;
import no.sikt.nva.approvals.domain.Handle;
import no.sikt.nva.approvals.domain.IdentifierPolicy;
import no.sikt.nva.approvals.domain.NamedIdentifier;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.events.SourceChangedEvent;
import no.unit.nva.commons.json.JsonUtils;
import no.unit.nva.identifiers.CustomerIdentifier;
import no.unit.nva.identifiers.SortableIdentifier;
import nva.commons.core.Environment;
import nva.commons.core.JacocoGenerated;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.document.EnhancedDocument;
import software.amazon.awssdk.enhanced.dynamodb.model.BatchGetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.GetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ReadBatch;
import software.amazon.awssdk.enhanced.dynamodb.model.TransactPutItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.TransactWriteItemsEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

// FIXME: Suppressing warning in order to upgrade PMD version
@SuppressWarnings("PMD.CouplingBetweenObjects")
public class DynamoDbApprovalRepository implements ApprovalRepository {

  private static final int BATCH_GET_ITEM_LIMIT = 80;
  private static final int TRANSACT_WRITE_ITEM_LIMIT = 80;
  private static final int FIRST_CHUNK = 0;
  private static final String APPROVAL_NOT_FOUND_MESSAGE = "Approval not found: %s";
  private static final String REVISION_NOT_FOUND_MESSAGE = "Approval revision not found: %s";
  private final DynamoDbTable<EnhancedDocument> table;
  private final DynamoDbEnhancedClient client;

  public DynamoDbApprovalRepository(DynamoDbClient client, Environment environment) {
    this.client = DynamoDbEnhancedClient.builder().dynamoDbClient(client).build();
    this.table = this.client.table(environment.readEnv(TABLE), documentTableSchema());
  }

  @JacocoGenerated
  public static ApprovalRepository defaultInstance(Environment environment) {
    return new DynamoDbApprovalRepository(defaultDynamoClient(environment), environment);
  }

  @Override
  public void save(ApprovalRevision revision) {
    var allDocuments = createDocuments(revision);
    if (allDocuments.size() <= TRANSACT_WRITE_ITEM_LIMIT) {
      saveDocumentsInTransaction(allDocuments);
    } else {
      splitToChunks(allDocuments, TRANSACT_WRITE_ITEM_LIMIT)
          .forEach(this::saveDocumentsInTransaction);
    }
  }

  @Override
  public void save(SourceChangedEvent event, UUID approvalIdentifier) {
    var request =
        PutItemEnhancedRequest.builder(EnhancedDocument.class)
            .item(EventDao.fromEvent(event, approvalIdentifier, Instant.now()).toEnhancedDocument())
            .conditionExpression(newDaoCondition())
            .build();
    try {
      table.putItem(request);
    } catch (ConditionalCheckFailedException ignored) {
    }
  }

  @Override
  public void save(SourceSnapshot snapshot) {
    var request =
        PutItemEnhancedRequest.builder(EnhancedDocument.class)
            .item(SourceSnapshotDao.fromSourceSnapshot(snapshot).toEnhancedDocument())
            .conditionExpression(newDaoCondition())
            .build();
    try {
      table.putItem(request);
    } catch (ConditionalCheckFailedException ignored) {
    }
  }

  @Override
  public void updateApproval(ApprovalRevision revision, SortableIdentifier expectedRevision) {
    var approval = revision.approval();
    var storedApprovalDao =
        fetchApprovalItem(approval.identifier())
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        APPROVAL_NOT_FOUND_MESSAGE.formatted(approval.identifier())));
    var storedIdentifiers =
        fetchRevision(storedApprovalDao, expectedRevision).approval().namedIdentifiers();
    var originalCreatedDate = storedApprovalDao.createdDate();
    var modifiedDate = revision.createdDate();

    var operations = new ArrayList<Operation>();
    operations.addAll(deleteOperations(storedIdentifiers, approval.namedIdentifiers()));
    operations.addAll(
        createOperations(approval.namedIdentifiers(), storedIdentifiers, modifiedDate));

    var approvalDao = ApprovalDao.fromApprovalRevision(revision, originalCreatedDate);
    var handleDao = HandleDao.fromHandle(approval.handle(), originalCreatedDate);
    var revisionDao = ApprovalRevisionDao.fromApprovalRevision(revision);
    updateIdentifiersForApproval(approvalDao, handleDao, revisionDao, operations, expectedRevision);
  }

  /**
   * Writes the first revision of an approval stored before revisions existed. Reconciles no
   * identifier items, so the revision must carry the identifiers already stored for the approval.
   */
  @Override
  @Deprecated
  public void backfillRevision(ApprovalRevision revision) {
    var approval = revision.approval();
    var storedApprovalDao =
        fetchApprovalItem(approval.identifier())
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        APPROVAL_NOT_FOUND_MESSAGE.formatted(approval.identifier())));
    var originalCreatedDate = storedApprovalDao.createdDate();
    var approvalDao = ApprovalDao.fromApprovalRevision(revision, originalCreatedDate);
    var handleDao = HandleDao.fromHandle(approval.handle(), originalCreatedDate);
    var revisionDao = ApprovalRevisionDao.fromApprovalRevision(revision);
    updateIdentifiersForApproval(approvalDao, handleDao, revisionDao, List.of(), null);
  }

  @Override
  public Optional<Approval> findByApprovalIdentifier(UUID approvalIdentifier) {
    return fetchApprovalItem(approvalIdentifier)
        .map(approvalDao -> fetchRevision(approvalDao, approvalDao.latestRevision()).approval());
  }

  @Override
  @Deprecated
  public Optional<Approval> findApproval(UUID approvalIdentifier) {
    var entities = fetchEntitiesByApprovalIdentifier(toDatabaseIdentifier(approvalIdentifier));
    return entities.isEmpty() ? Optional.empty() : Optional.of(constructApproval(entities));
  }

  private List<DatabaseEntry> fetchEntitiesByApprovalIdentifier(String databaseIdentifier) {
    return table
        .index(GSI1)
        .query(keyEqualTo(Key.builder().partitionValue(databaseIdentifier).build()))
        .stream()
        .map(Page::items)
        .flatMap(List::stream)
        .map(EnhancedDocument::toJson)
        .map(this::toDatabaseEntity)
        .toList();
  }

  @Override
  public Optional<Approval> findByHandle(Handle handle) {
    var databaseIdentifier = HandleDao.toDatabaseIdentifier(handle);
    var entities =
        table
            .index(GSI2)
            .query(keyEqualTo(Key.builder().partitionValue(databaseIdentifier).build()))
            .stream()
            .map(Page::items)
            .flatMap(List::stream)
            .map(EnhancedDocument::toJson)
            .map(this::toDatabaseEntity)
            .toList();
    return entities.isEmpty() ? Optional.empty() : Optional.of(constructApproval(entities));
  }

  @Override
  public List<NamedIdentifierQueryObject> findIdentifiers(
      Collection<NamedIdentifier> namedIdentifiers) {
    if (namedIdentifiers.isEmpty()) {
      return List.of();
    }
    var keys = namedIdentifiers.stream().map(IdentifierDao::primaryKey).toList();

    return splitToChunks(keys, BATCH_GET_ITEM_LIMIT).stream()
        .flatMap(keyBatch -> fetchIdentifiersBatch(keyBatch).stream())
        .distinct()
        .toList();
  }

  @Override
  public Optional<IdentifierPolicy> findIdentifierPolicy(CustomerIdentifier customerIdentifier) {
    return fetchIdentifierPolicy(customerIdentifier).map(IdentifierPolicyDao::toIdentifierPolicy);
  }

  @Override
  public void saveIdentifierPolicy(
      CustomerIdentifier customerIdentifier, IdentifierPolicy identifierPolicy) {
    var createdDate =
        fetchIdentifierPolicy(customerIdentifier)
            .map(IdentifierPolicyDao::createdDate)
            .orElseGet(Instant::now);
    table.putItem(
        IdentifierPolicyDao.fromIdentifierPolicy(customerIdentifier, identifierPolicy, createdDate)
            .toEnhancedDocument());
  }

  private static <T> List<List<T>> splitToChunks(List<T> list, int chunkSize) {
    return IntStream.range(0, (list.size() + chunkSize - 1) / chunkSize)
        .mapToObj(
            chunkIndex ->
                list.subList(
                    chunkIndex * chunkSize, Math.min((chunkIndex + 1) * chunkSize, list.size())))
        .toList();
  }

  private static Approval constructApproval(List<DatabaseEntry> entities) {
    var handle = getHandle(entities);
    var identifiers = getIdentifiers(entities);
    var approvalDao = getApproval(entities);
    return new Approval(
        approvalDao.identifier(),
        identifiers,
        approvalDao.source(),
        handle,
        approvalDao.customerIdentifier(),
        approvalDao.latestRevision());
  }

  private static Handle getHandle(List<DatabaseEntry> entities) {
    return entities.stream()
        .filter(HandleDao.class::isInstance)
        .map(HandleDao.class::cast)
        .findFirst()
        .map(HandleDao::toHandle)
        .orElseThrow(() -> new IllegalStateException("Handle not found for approval"));
  }

  private static List<NamedIdentifier> getIdentifiers(List<DatabaseEntry> entities) {
    return entities.stream()
        .filter(IdentifierDao.class::isInstance)
        .map(IdentifierDao.class::cast)
        .map(IdentifierDao::toIdentifier)
        .toList();
  }

  private static ApprovalDao getApproval(List<DatabaseEntry> entities) {
    return entities.stream()
        .filter(ApprovalDao.class::isInstance)
        .map(ApprovalDao.class::cast)
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("Approval not found"));
  }

  private static Expression newDaoCondition() {
    return Expression.builder()
        .expression("attribute_not_exists(#pk) AND attribute_not_exists(#sk)")
        .expressionNames(Map.of("#pk", PK0, "#sk", SK0))
        .build();
  }

  private static TransactPutItemEnhancedRequest<EnhancedDocument> newItemRequest(
      EnhancedDocument document) {
    return TransactPutItemEnhancedRequest.builder(EnhancedDocument.class)
        .item(document)
        .conditionExpression(newDaoCondition())
        .build();
  }

  private static List<Operation> deleteOperations(
      Collection<NamedIdentifier> storedIdentifiers,
      Collection<NamedIdentifier> updatedIdentifiers) {
    return identifiersNotIn(storedIdentifiers, updatedIdentifiers).stream()
        .map(IdentifierDao::primaryKey)
        .<Operation>map(Operation.DeleteIdentifier::new)
        .toList();
  }

  private static List<Operation> createOperations(
      Collection<NamedIdentifier> updatedIdentifiers,
      Collection<NamedIdentifier> storedIdentifiers,
      Instant createdDate) {
    return identifiersNotIn(updatedIdentifiers, storedIdentifiers).stream()
        .map(namedIdentifier -> IdentifierDao.fromIdentifier(namedIdentifier, createdDate))
        .<Operation>map(Operation.CreateIdentifier::new)
        .toList();
  }

  private static List<NamedIdentifier> identifiersNotIn(
      Collection<NamedIdentifier> namedIdentifiers, Collection<NamedIdentifier> otherIdentifiers) {
    return namedIdentifiers.stream()
        .filter(namedIdentifier -> !otherIdentifiers.contains(namedIdentifier))
        .toList();
  }

  private Optional<IdentifierPolicyDao> fetchIdentifierPolicy(
      CustomerIdentifier customerIdentifier) {
    return Optional.ofNullable(table.getItem(IdentifierPolicyDao.primaryKey(customerIdentifier)))
        .map(EnhancedDocument::toJson)
        .map(IdentifierPolicyDao::fromJson);
  }

  private List<NamedIdentifierQueryObject> fetchIdentifiersBatch(List<Key> keys) {
    var readBatchBuilder = ReadBatch.builder(EnhancedDocument.class).mappedTableResource(table);

    keys.forEach(readBatchBuilder::addGetItem);

    var batchRequest =
        BatchGetItemEnhancedRequest.builder().addReadBatch(readBatchBuilder.build()).build();

    var batchResults = client.batchGetItem(batchRequest);

    return batchResults.resultsForTable(table).stream()
        .map(EnhancedDocument::toJson)
        .map(NamedIdentifierQueryObject::fromJson)
        .toList();
  }

  private void saveDocumentsInTransaction(List<EnhancedDocument> documents) {
    var requestBuilder = TransactWriteItemsEnhancedRequest.builder();

    documents.forEach(document -> requestBuilder.addPutItem(table, newItemRequest(document)));

    client.transactWriteItems(requestBuilder.build());
  }

  private void updateIdentifiersForApproval(
      ApprovalDao approvalDao,
      HandleDao handleDao,
      ApprovalRevisionDao revisionDao,
      List<Operation> operations,
      SortableIdentifier expectedRevision) {
    var chunks = splitToChunks(operations, TRANSACT_WRITE_ITEM_LIMIT);
    if (chunks.isEmpty()) {
      sendTransaction(approvalDao, handleDao, revisionDao, List.of(), expectedRevision, true);
      return;
    }
    IntStream.range(0, chunks.size())
        .forEach(
            chunkIndex ->
                sendTransaction(
                    approvalDao,
                    handleDao,
                    revisionDao,
                    chunks.get(chunkIndex),
                    expectedRevision,
                    chunkIndex == FIRST_CHUNK));
  }

  private void sendTransaction(
      ApprovalDao approvalDao,
      HandleDao handleDao,
      ApprovalRevisionDao revisionDao,
      List<Operation> operations,
      SortableIdentifier expectedRevision,
      boolean includeApproval) {
    var requestBuilder = TransactWriteItemsEnhancedRequest.builder();
    if (includeApproval) {
      requestBuilder.addPutItem(
          table, conditionalPut(approvalDao.toEnhancedDocument(handleDao), expectedRevision));
      requestBuilder.addPutItem(table, newItemRequest(revisionDao.toEnhancedDocument()));
    }
    operations.forEach(
        operation -> addOperation(requestBuilder, operation, approvalDao, handleDao));
    try {
      client.transactWriteItems(requestBuilder.build());
    } catch (TransactionCanceledException exception) {
      throw includeApproval
          ? toModifiedExceptionIfConditionFailed(exception, approvalDao.identifier())
          : exception;
    }
  }

  private void addOperation(
      TransactWriteItemsEnhancedRequest.Builder requestBuilder,
      Operation operation,
      ApprovalDao approvalDao,
      HandleDao handleDao) {
    switch (operation) {
      case Operation.DeleteIdentifier(var primaryKey) ->
          requestBuilder.addDeleteItem(table, primaryKey);
      case Operation.CreateIdentifier(var identifierDao) ->
          requestBuilder.addPutItem(
              table, newItemRequest(identifierDao.toEnhancedDocument(approvalDao, handleDao)));
    }
  }

  private Optional<ApprovalDao> fetchApprovalItem(UUID approvalIdentifier) {
    var databaseIdentifier = toDatabaseIdentifier(approvalIdentifier);
    return fetchItem(databaseIdentifier, databaseIdentifier)
        .map(EnhancedDocument::toJson)
        .map(this::toDatabaseEntity)
        .map(ApprovalDao.class::cast);
  }

  private ApprovalRevision fetchRevision(
      ApprovalDao approvalDao, SortableIdentifier revisionIdentifier) {
    var partitionKey = approvalDao.getDatabaseIdentifier();
    var sortKey = ApprovalRevisionDao.CHANGE_KEY_PREFIX + revisionIdentifier;
    return fetchItem(partitionKey, sortKey)
        .map(EnhancedDocument::toJson)
        .map(ChangeDao::fromJson)
        .map(ApprovalRevisionDao.class::cast)
        .map(ApprovalRevisionDao::toChange)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    REVISION_NOT_FOUND_MESSAGE.formatted(revisionIdentifier)));
  }

  private Optional<EnhancedDocument> fetchItem(String partitionKey, String sortKey) {
    var key = Key.builder().partitionValue(partitionKey).sortValue(sortKey).build();
    var request = GetItemEnhancedRequest.builder().key(key).consistentRead(true).build();
    return Optional.ofNullable(table.getItem(request));
  }

  private DatabaseEntry toDatabaseEntity(String value) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readValue(value, DatabaseEntry.class))
        .orElseThrow();
  }

  private List<EnhancedDocument> createDocuments(ApprovalRevision revision) {
    var approval = revision.approval();
    var createdDate = revision.createdDate();
    var approvalDao = ApprovalDao.fromApprovalRevision(revision, createdDate);
    var handleDao = HandleDao.fromHandle(approval.handle(), createdDate);

    var documents = new ArrayList<EnhancedDocument>();
    documents.add(handleDao.toEnhancedDocument(approvalDao));
    documents.add(approvalDao.toEnhancedDocument(handleDao));
    documents.add(ApprovalRevisionDao.fromApprovalRevision(revision).toEnhancedDocument());
    documents.addAll(createIdentifierDocuments(approval, approvalDao, handleDao, createdDate));
    return documents;
  }

  private List<EnhancedDocument> createIdentifierDocuments(
      Approval approval, ApprovalDao approvalDao, HandleDao handleDao, Instant createdDate) {
    return approval.namedIdentifiers().stream()
        .map(
            namedIdentifier ->
                IdentifierDao.fromIdentifier(namedIdentifier, createdDate)
                    .toEnhancedDocument(approvalDao, handleDao))
        .toList();
  }

  public sealed interface Operation {

    record CreateIdentifier(IdentifierDao identifierDao) implements Operation {}

    record DeleteIdentifier(Key primaryKey) implements Operation {}
  }
}
