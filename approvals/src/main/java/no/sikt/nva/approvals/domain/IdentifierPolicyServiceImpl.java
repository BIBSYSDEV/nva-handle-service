package no.sikt.nva.approvals.domain;

import no.sikt.nva.approvals.persistence.ApprovalRepository;
import no.sikt.nva.approvals.persistence.DynamoDbApprovalRepository;
import no.unit.nva.identifiers.CustomerIdentifier;
import nva.commons.core.Environment;
import nva.commons.core.JacocoGenerated;

public class IdentifierPolicyServiceImpl implements IdentifierPolicyService {

  private final ApprovalRepository approvalRepository;

  public IdentifierPolicyServiceImpl(ApprovalRepository approvalRepository) {
    this.approvalRepository = approvalRepository;
  }

  @JacocoGenerated
  public static IdentifierPolicyService defaultInstance(Environment environment) {
    return new IdentifierPolicyServiceImpl(DynamoDbApprovalRepository.defaultInstance(environment));
  }

  @Override
  public IdentifierPolicy getIdentifierPolicy(CustomerIdentifier customerIdentifier) {
    return approvalRepository
        .findIdentifierPolicy(customerIdentifier)
        .orElse(IdentifierPolicy.DENY_ALL);
  }
}
