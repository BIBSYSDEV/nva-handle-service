package no.sikt.nva.approvals.domain;

import no.unit.nva.identifiers.CustomerIdentifier;

@SuppressWarnings("PMD.ImplicitFunctionalInterface")
public interface IdentifierPolicyService {

  IdentifierPolicy getIdentifierPolicy(CustomerIdentifier customerIdentifier);
}
