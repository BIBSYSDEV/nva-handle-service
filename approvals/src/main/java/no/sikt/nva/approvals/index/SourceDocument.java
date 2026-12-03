package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Optional;
import no.unit.nva.commons.json.JsonUtils;

record SourceDocument(String body, ObjectNode json) {

  static final String NOT_JSON_OBJECT_MESSAGE =
      "Snapshot content of approval %s is not a JSON object";

  static Optional<SourceDocument> parse(String body) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readTree(body))
        .toOptional()
        .filter(ObjectNode.class::isInstance)
        .map(json -> new SourceDocument(body, (ObjectNode) json));
  }
}
