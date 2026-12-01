package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import no.unit.nva.commons.json.JsonUtils;

final class SourceMappings {

  private static final String CONTEXT_PROPERTY = "@context";
  private static final SourceMapping CTIS_CLINICAL_TRIAL =
      SourceMapping.fromResources(
          Set.of(
              URI.create("https://api.legemiddelverket.no/ctis/context/clinical-trial.json"),
              URI.create("https://st-api.legemiddelverket.no/ctis/context/clinical-trial.json")),
          "sources/ctis/clinical-trial-context.json",
          "sources/ctis/clinical-trial-index-frame.json",
          "sources/ctis/clinical-trial-view-frame.json");
  private static final List<SourceMapping> MAPPINGS = List.of(CTIS_CLINICAL_TRIAL);

  private SourceMappings() {}

  static Optional<SourceMapping> find(String body) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readTree(body))
        .toOptional()
        .map(json -> json.path(CONTEXT_PROPERTY))
        .stream()
        .flatMap(SourceMappings::contextReferences)
        .flatMap(SourceMappings::mappingOf)
        .findFirst();
  }

  private static Stream<URI> contextReferences(JsonNode context) {
    var references = context.isArray() ? context.valueStream() : Stream.of(context);
    return references
        .filter(JsonNode::isTextual)
        .map(JsonNode::textValue)
        .flatMap(reference -> attempt(() -> URI.create(reference)).toOptional().stream());
  }

  private static Stream<SourceMapping> mappingOf(URI context) {
    return MAPPINGS.stream().filter(mapping -> mapping.contexts().contains(context));
  }
}
