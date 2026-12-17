package no.sikt.nva.approvals.index;

import java.net.URI;
import java.util.Optional;
import no.sikt.nva.approvals.domain.IdentifierPolicyService;
import no.sikt.nva.approvals.domain.SourceConfig;
import no.unit.nva.identifiers.CustomerIdentifier;

@FunctionalInterface
public interface SourceMappingResolver {

  Optional<SourceMapping> resolve(CustomerIdentifier customerIdentifier, URI source);

  static SourceMappingResolver fromIdentifierPolicies(IdentifierPolicyService policies) {
    return (customerIdentifier, source) ->
        policies
            .getIdentifierPolicy(customerIdentifier)
            .findSourceConfig(source)
            .flatMap(SourceConfig::mappingName)
            .flatMap(SourceMappings::named);
  }
}
