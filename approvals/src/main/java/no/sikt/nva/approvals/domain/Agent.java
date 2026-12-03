package no.sikt.nva.approvals.domain;

import no.unit.nva.identifiers.CustomerIdentifier;

public record Agent(CustomerIdentifier customerIdentifier, String clientIdentifier) {}
