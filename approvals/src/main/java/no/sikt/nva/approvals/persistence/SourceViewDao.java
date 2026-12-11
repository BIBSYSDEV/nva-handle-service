package no.sikt.nva.approvals.persistence;

import static java.util.Objects.isNull;
import static no.sikt.nva.approvals.persistence.ApprovalDao.toDatabaseIdentifier;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.PK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.SK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.STRING;
import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;
import no.sikt.nva.approvals.domain.SourceView;
import no.sikt.nva.approvals.domain.SourceViewUpdate;
import no.sikt.nva.approvals.domain.StoredSourceView;
import no.sikt.nva.approvals.domain.ViewStatus;
import no.unit.nva.commons.json.JsonUtils;
import no.unit.nva.identifiers.SortableIdentifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.enhanced.dynamodb.document.EnhancedDocument;

@JsonTypeName("SourceView")
public record SourceViewDao(
    UUID approvalIdentifier,
    SortableIdentifier snapshotIdentifier,
    int viewVersion,
    JsonNode view,
    ViewStatus status,
    Instant createdDate,
    Instant modifiedDate)
    implements DatabaseEntry {

  public static final String SORT_KEY = "SourceView";
  private static final Logger LOGGER = LoggerFactory.getLogger(SourceViewDao.class);
  private static final String UNREADABLE_VIEW_MESSAGE =
      "Stored source view of approval {} can not be read and will be rebuilt";

  public static SourceViewDao fromSourceViewUpdate(
      SourceViewUpdate update, ViewStatus status, Instant createdDate, Instant modifiedDate) {
    return new SourceViewDao(
        update.approvalIdentifier(),
        update.snapshotIdentifier(),
        update.viewVersion(),
        JsonUtils.dtoObjectMapper.valueToTree(update.view()),
        status,
        createdDate,
        modifiedDate);
  }

  public static SourceViewDao fromJson(String json) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readValue(json, SourceViewDao.class))
        .orElseThrow();
  }

  public StoredSourceView toStoredSourceView() {
    return new StoredSourceView(
        approvalIdentifier,
        snapshotIdentifier,
        viewVersion,
        readView(),
        viewStatus(),
        createdDate,
        modifiedDate);
  }

  public EnhancedDocument toEnhancedDocument() {
    return EnhancedDocument.builder()
        .json(toJsonString())
        .put(PK0, toDatabaseIdentifier(approvalIdentifier), STRING)
        .put(SK0, getDatabaseIdentifier(), STRING)
        .build();
  }

  @Override
  public String getDatabaseIdentifier() {
    return SORT_KEY;
  }

  private ViewStatus viewStatus() {
    return isNull(status) ? ViewStatus.LIVE : status;
  }

  private SourceView readView() {
    return attempt(() -> JsonUtils.dtoObjectMapper.treeToValue(view, SourceView.class))
        .orElse(failure -> skipUnreadableView(failure.getException()));
  }

  private SourceView skipUnreadableView(Exception exception) {
    LOGGER.warn(UNREADABLE_VIEW_MESSAGE, approvalIdentifier, exception);
    return null;
  }
}
