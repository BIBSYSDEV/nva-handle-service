package no.sikt.nva.approvals.rest;

import static no.sikt.nva.approvals.utils.UriConstants.clientId;

import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.fasterxml.jackson.annotation.JsonTypeName;
import java.net.URI;
import java.util.Optional;
import no.sikt.nva.approvals.domain.Agent;
import no.unit.nva.identifiers.CustomerIdentifier;

@JsonTypeInfo(use = Id.NAME, property = "type")
@JsonTypeName("SoftwareAgent")
public record SoftwareAgent(URI id, URI actedOnBehalfOf) {

  static SoftwareAgent actingFor(Agent agent, String apiHost) {
    return new SoftwareAgent(
        constructClient(agent.clientIdentifier(), apiHost),
        constructCustomer(agent.customerIdentifier(), apiHost));
  }

  private static URI constructClient(String clientIdentifier, String apiHost) {
    return Optional.ofNullable(clientIdentifier)
        .map(identifier -> clientId(apiHost, identifier))
        .orElse(null);
  }

  private static URI constructCustomer(CustomerIdentifier customerIdentifier, String apiHost) {
    return Optional.ofNullable(customerIdentifier)
        .map(identifier -> identifier.toId(apiHost))
        .orElse(null);
  }
}
