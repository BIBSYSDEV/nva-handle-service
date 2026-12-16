package no.sikt.nva.approvals.domain;

import static java.time.temporal.ChronoUnit.MICROS;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import no.sikt.nva.approvals.snapshot.CreateSnapshotRequest;
import no.unit.nva.identifiers.SortableIdentifier;

public record SourceSnapshot(
    SortableIdentifier identifier,
    UUID approvalIdentifier,
    Agent agent,
    Trigger activity,
    URI source,
    Content content,
    Instant createdDate)
    implements Change {

  public static SourceSnapshot create(
      CreateSnapshotRequest createSnapshotRequest, Content content, Instant createdDate) {
    var truncatedCreatedDate = createdDate.truncatedTo(MICROS);
    return new SourceSnapshot(
        createIdentifier(truncatedCreatedDate),
        createSnapshotRequest.approvalIdentifier(),
        createSnapshotRequest.agent(),
        createSnapshotRequest.trigger(),
        createSnapshotRequest.source(),
        content,
        truncatedCreatedDate);
  }

  public Optional<FetchedContent> fetchedContent() {
    return content instanceof FetchedContent fetchedContent
        ? Optional.of(fetchedContent)
        : Optional.empty();
  }

  /**
   * The identifier is ordered by when the snapshot was created, not by its trigger. The order
   * follows the clock of the instance that created the snapshot, at millisecond precision.
   */
  private static SortableIdentifier createIdentifier(Instant createdDate) {
    return SortableIdentifier.create(createdDate, UUID.randomUUID());
  }
}
