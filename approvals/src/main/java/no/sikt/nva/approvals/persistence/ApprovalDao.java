package no.sikt.nva.approvals.persistence;

import static no.sikt.nva.approvals.persistence.DynamoDbConstants.PK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.PK1;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.PK2;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.SK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.SK1;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.SK2;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.STRING;
import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import no.sikt.nva.approvals.domain.ApprovalRevision;
import no.unit.nva.commons.json.JsonUtils;
import no.unit.nva.identifiers.CustomerIdentifier;
import no.unit.nva.identifiers.SortableIdentifier;
import nva.commons.core.StringUtils;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.document.EnhancedDocument;

@JsonTypeInfo(use = Id.NAME, property = "type")
@JsonTypeName(ApprovalDao.TYPE)
public record ApprovalDao(
    UUID identifier,
    URI source,
    CustomerIdentifier customerIdentifier,
    Instant createdDate,
    Instant modifiedDate,
    SortableIdentifier latestRevision)
    implements DatabaseEntry {

  public static final String TYPE = "Approval";
  public static final String LATEST_REVISION = "latestRevision";

  public static ApprovalDao fromApprovalRevision(ApprovalRevision revision, Instant createdDate) {
    var approval = revision.approval();
    return new ApprovalDao(
        approval.identifier(),
        approval.source(),
        approval.customerIdentifier(),
        createdDate,
        revision.createdDate(),
        revision.identifier());
  }

  public static ApprovalDao fromJson(String json) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readValue(json, ApprovalDao.class))
        .orElseThrow();
  }

  public static Key primaryKey(UUID identifier) {
    var databaseIdentifier = toDatabaseIdentifier(identifier);
    return Key.builder().partitionValue(databaseIdentifier).sortValue(databaseIdentifier).build();
  }

  @Override
  public String getDatabaseIdentifier() {
    return "Approval:%s".formatted(identifier.toString());
  }

  public static String toDatabaseIdentifier(UUID identifier) {
    return "Approval:%s".formatted(identifier.toString());
  }

  public static UUID identifierFromDatabaseIdentifier(String identifier) {
    return UUID.fromString(identifier.replace("Approval:", StringUtils.EMPTY_STRING));
  }

  public EnhancedDocument toEnhancedDocument(HandleDao handleDao) {
    return EnhancedDocument.builder()
        .json(toJsonString())
        .put(PK0, getDatabaseIdentifier(), STRING)
        .put(SK0, getDatabaseIdentifier(), STRING)
        .put(PK1, getDatabaseIdentifier(), STRING)
        .put(SK1, getDatabaseIdentifier(), STRING)
        .put(PK2, handleDao.getDatabaseIdentifier(), STRING)
        .put(SK2, handleDao.getDatabaseIdentifier(), STRING)
        .build();
  }
}
