package no.sikt.nva.approvals.persistence;

import static no.sikt.nva.approvals.persistence.ApprovalDao.toDatabaseIdentifier;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.PK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.SK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.STRING;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.annotation.JsonValue;
import java.net.URI;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import no.sikt.nva.approvals.domain.Agent;
import no.sikt.nva.approvals.domain.ApprovalActivity;
import no.sikt.nva.approvals.domain.ApprovalRevisionTrigger;
import no.sikt.nva.approvals.domain.Content;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.NotFoundContent;
import no.sikt.nva.approvals.domain.SourceChangedEventTrigger;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.domain.Trigger;
import no.unit.nva.commons.json.JsonSerializable;
import no.unit.nva.identifiers.CustomerIdentifier;
import no.unit.nva.identifiers.SortableIdentifier;
import software.amazon.awssdk.enhanced.dynamodb.document.EnhancedDocument;

@JsonTypeInfo(use = Id.NAME, property = "type")
@JsonTypeName("SourceSnapshot")
public record SourceSnapshotDao(
    SortableIdentifier identifier,
    UUID approvalIdentifier,
    CustomerIdentifier customerIdentifier,
    String clientIdentifier,
    Activity activity,
    SortableIdentifier eventIdentifier,
    String cloudEventIdentifier,
    URI source,
    String contentType,
    String body,
    String contentHash,
    ContentStatus contentStatus,
    Instant createdDate)
    implements JsonSerializable, ChangeDao {

  private static final String SNAPSHOT_KEY = "Change:%s";

  public static SourceSnapshotDao fromSourceSnapshot(SourceSnapshot snapshot) {
    var agent = snapshot.agent();
    var content = snapshot.fetchedContent();
    return new SourceSnapshotDao(
        snapshot.identifier(),
        snapshot.approvalIdentifier(),
        agent.customerIdentifier(),
        agent.clientIdentifier(),
        Activity.fromValue(snapshot.activity().activityType()),
        snapshot.activity().identifier(),
        cloudEventIdentifierOf(snapshot.activity()),
        snapshot.source(),
        content.map(FetchedContent::type).orElse(null),
        content.map(FetchedContent::body).orElse(null),
        content.map(FetchedContent::hash).orElse(null),
        contentStatus(snapshot.content()),
        snapshot.createdDate());
  }

  private static ContentStatus contentStatus(Content content) {
    return switch (content) {
      case FetchedContent _ -> ContentStatus.FETCHED;
      case NotFoundContent _ -> ContentStatus.NOT_FOUND;
    };
  }

  private Content content() {
    return ContentStatus.NOT_FOUND == contentStatus
        ? new NotFoundContent()
        : new FetchedContent(contentType, body, contentHash);
  }

  @Override
  public SourceSnapshot toChange() {
    return new SourceSnapshot(
        identifier,
        approvalIdentifier,
        new Agent(customerIdentifier, clientIdentifier),
        toTrigger(),
        source,
        content(),
        createdDate);
  }

  private static String cloudEventIdentifierOf(Trigger trigger) {
    return Optional.ofNullable(trigger)
        .filter(SourceChangedEventTrigger.class::isInstance)
        .map(SourceChangedEventTrigger.class::cast)
        .map(SourceChangedEventTrigger::cloudEventIdentifier)
        .orElse(null);
  }

  private Trigger toTrigger() {
    return Activity.SOURCE_CHANGE == activity
        ? new SourceChangedEventTrigger(eventIdentifier, cloudEventIdentifier)
        : new ApprovalRevisionTrigger(
            eventIdentifier, ApprovalActivity.fromValue(activity.getValue()));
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
    return SNAPSHOT_KEY.formatted(identifier);
  }

  /** Snapshots stored before the source could be absent have no status and hold fetched content. */
  public enum ContentStatus {
    FETCHED("Fetched"),
    NOT_FOUND("NotFound");

    private static final String UNKNOWN_STATUS_MESSAGE =
        "Unknown content status, expected Fetched or NotFound";

    private final String value;

    ContentStatus(String value) {
      this.value = value;
    }

    @JsonCreator
    public static ContentStatus fromValue(String value) {
      return Arrays.stream(values())
          .filter(contentStatus -> contentStatus.value.equals(value))
          .findFirst()
          .orElseThrow(() -> new IllegalArgumentException(UNKNOWN_STATUS_MESSAGE));
    }

    @JsonValue
    public String getValue() {
      return value;
    }
  }

  public enum Activity {
    CREATE_APPROVAL("CreateApproval"),
    UPDATE_APPROVAL("UpdateApproval"),
    SOURCE_CHANGE("SourceChange");

    private final String value;

    Activity(String value) {
      this.value = value;
    }

    @JsonCreator
    public static Activity fromValue(String value) {
      return Arrays.stream(values())
          .filter(activity -> activity.value.equals(value))
          .findFirst()
          .orElseThrow();
    }

    @JsonValue
    public String getValue() {
      return value;
    }
  }
}
