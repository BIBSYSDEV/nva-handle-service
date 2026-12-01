package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.apicatalog.jsonld.JsonLd;
import com.apicatalog.jsonld.JsonLdError;
import com.apicatalog.jsonld.document.Document;
import com.apicatalog.jsonld.document.JsonDocument;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.json.JsonObject;
import java.util.Optional;
import no.sikt.nva.approvals.domain.Content;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.unit.nva.commons.json.JsonUtils;
import nva.commons.core.ioutils.IoUtils;

final class SourceFramer {

  private SourceFramer() {}

  static boolean isMissingContent(SourceSnapshot snapshot) {
    return Optional.ofNullable(snapshot.content()).map(Content::body).isEmpty();
  }

  static boolean isNotJsonObject(String body) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readTree(body))
        .toOptional()
        .filter(JsonNode::isObject)
        .isEmpty();
  }

  static JsonObject frame(String body, SourceMapping mapping, Document frame) throws JsonLdError {
    return JsonLd.frame(JsonDocument.of(IoUtils.stringToStream(body)), frame)
        .loader(mapping::loadContext)
        .get();
  }
}
