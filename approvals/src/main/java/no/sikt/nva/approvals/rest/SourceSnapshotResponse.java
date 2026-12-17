package no.sikt.nva.approvals.rest;

import static com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL;
import static no.sikt.nva.approvals.utils.UriConstants.CONTEXT_PROPERTY;
import static no.sikt.nva.approvals.utils.UriConstants.changeId;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.net.URI;
import java.time.Instant;
import no.sikt.nva.approvals.domain.ApprovalRevisionTrigger;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.SourceChangedEventTrigger;
import no.sikt.nva.approvals.domain.SourceSnapshot;

@JsonInclude(NON_NULL)
@JsonTypeName("SourceSnapshot")
public record SourceSnapshotResponse(
    @JsonProperty(CONTEXT_PROPERTY) URI context,
    URI id,
    URI specializationOf,
    Instant generatedAtTime,
    String mediaType,
    Checksum checksum,
    Activity wasGeneratedBy)
    implements ChangeResponse {

  private static final String CHECKSUM_ALGORITHM = "sha256";

  public static SourceSnapshotResponse create(SourceSnapshot snapshot, String apiHost) {
    var content = snapshot.fetchedContent();
    return new SourceSnapshotResponse(
        null,
        changeId(apiHost, snapshot.approvalIdentifier(), snapshot.identifier()),
        snapshot.source(),
        snapshot.createdDate(),
        content.map(FetchedContent::type).orElse(null),
        content.map(FetchedContent::hash).map(SourceSnapshotResponse::checksum).orElse(null),
        activity(snapshot, apiHost));
  }

  @Override
  public ChangeResponse withContext(URI context) {
    return new SourceSnapshotResponse(
        context, id, specializationOf, generatedAtTime, mediaType, checksum, wasGeneratedBy);
  }

  private static Checksum checksum(String contentHash) {
    return new Checksum(CHECKSUM_ALGORITHM, contentHash);
  }

  private static Activity activity(SourceSnapshot snapshot, String apiHost) {
    var agent = SoftwareAgent.actingFor(snapshot.agent(), apiHost);
    return switch (snapshot.activity()) {
      case SourceChangedEventTrigger _ -> SourceIngestion.create(snapshot, apiHost);
      case ApprovalRevisionTrigger trigger ->
          Activity.fromApprovalActivity(trigger.activity(), agent);
    };
  }

  @JsonTypeInfo(use = Id.NAME, property = "type")
  @JsonTypeName("Checksum")
  public record Checksum(String algorithm, String checksumValue) {}
}
