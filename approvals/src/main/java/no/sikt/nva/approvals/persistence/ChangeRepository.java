package no.sikt.nva.approvals.persistence;

import java.util.Optional;
import java.util.UUID;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.ApprovalRevision;
import no.sikt.nva.approvals.domain.Change;
import no.sikt.nva.approvals.domain.ChangeList;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.unit.nva.identifiers.SortableIdentifier;

public interface ChangeRepository {

  ChangeList listChangesByApproval(Approval approval, SortableIdentifier after, int pageSize);

  Optional<Change> findChange(UUID approvalIdentifier, SortableIdentifier changeIdentifier);

  Optional<SourceSnapshot> findLatestSnapshot(UUID approvalIdentifier);

  Optional<SourceSnapshot> findLatestSnapshotConsistently(UUID approvalIdentifier);

  Optional<ApprovalRevision> findLatestRevision(UUID approvalIdentifier);
}
