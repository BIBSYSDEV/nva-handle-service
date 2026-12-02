package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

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

  static Optional<SourceMapping> find(SourceDocument document) {
    var references = contextReferences(document.json().path(CONTEXT_PROPERTY));
    return MAPPINGS.stream().filter(mapping -> coversAll(mapping, references)).findFirst();
  }

  private static List<String> contextReferences(JsonNode context) {
    var references = context.isArray() ? context.valueStream() : Stream.of(context);
    return references.filter(JsonNode::isTextual).map(JsonNode::textValue).toList();
  }

  private static boolean coversAll(SourceMapping mapping, List<String> references) {
    return !references.isEmpty()
        && references.stream().allMatch(reference -> isContextOf(mapping, reference));
  }

  private static boolean isContextOf(SourceMapping mapping, String reference) {
    return attempt(() -> URI.create(reference))
        .toOptional()
        .filter(mapping.contexts()::contains)
        .isPresent();
  }
}
