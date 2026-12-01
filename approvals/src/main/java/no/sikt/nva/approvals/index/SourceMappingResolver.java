package no.sikt.nva.approvals.index;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import no.sikt.nva.approvals.domain.IdentifierPolicyService;
import no.sikt.nva.approvals.domain.SourceConfig;

@FunctionalInterface
public interface SourceMappingResolver {

  Optional<SourceMapping> resolve(UUID customerIdentifier, URI source);

  static SourceMappingResolver fromIdentifierPolicies(IdentifierPolicyService policies) {
    return (customerIdentifier, source) ->
        policies
            .getIdentifierPolicy(customerIdentifier)
            .findSourceConfig(source)
            .flatMap(SourceConfig::mappingName)
            .flatMap(SourceMappings::named);
  }
}
