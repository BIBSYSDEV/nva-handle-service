package no.sikt.nva.approvals.domain;

import java.time.Instant;
import java.util.UUID;
import no.unit.nva.identifiers.SortableIdentifier;

public record StoredSourceView(
    UUID approvalIdentifier,
    SortableIdentifier snapshotIdentifier,
    int viewVersion,
    SourceView view,
    ViewStatus status,
    Instant createdDate,
    Instant modifiedDate) {}
