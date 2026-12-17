package no.sikt.nva.approvals.index;

import com.apicatalog.jsonld.JsonLd;
import com.apicatalog.jsonld.JsonLdError;
import com.apicatalog.jsonld.document.Document;
import com.apicatalog.jsonld.document.JsonDocument;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;
import java.util.List;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import nva.commons.core.ioutils.IoUtils;

final class SourceFramer {

  private static final String CONTEXT_KEYWORD = "@context";
  private static final String GRAPH_KEYWORD = "@graph";
  private static final List<String> TEXT_FIELDS =
      List.of("title", "name", "firstName", "lastName", "fullName");
  private static final List<String> LANGUAGES_BY_PREFERENCE = List.of("nb", "nn", "en");

  private SourceFramer() {}

  static Optional<String> contentBody(SourceSnapshot snapshot) {
    return snapshot.fetchedContent().map(FetchedContent::body);
  }

  static boolean isMissingContent(SourceSnapshot snapshot) {
    return contentBody(snapshot).isEmpty();
  }

  static JsonObject frame(SourceDocument document, SourceMapping mapping, Document frame)
      throws JsonLdError {
    return JsonLd.frame(JsonDocument.of(IoUtils.stringToStream(document.body())), frame)
        .loader(mapping::loadContext)
        .get();
  }

  static <T extends JsonNode> T withSingleTexts(T framed) {
    TEXT_FIELDS.forEach(
        field ->
            framed.findParents(field).stream()
                .map(ObjectNode.class::cast)
                .forEach(parent -> parent.set(field, singleText(parent.get(field)))));
    return framed;
  }

  static boolean isEmpty(JsonObject framed) {
    return framed.entrySet().stream()
        .allMatch(property -> isContext(property) || isEmptyGraph(property));
  }

  private static JsonNode singleText(JsonNode text) {
    return switch (text) {
      case ObjectNode textPerLanguage -> singleText(textOfPreferredLanguage(textPerLanguage));
      case ArrayNode texts -> texts.isEmpty() ? NullNode.getInstance() : singleText(texts.get(0));
      default -> text;
    };
  }

  private static JsonNode textOfPreferredLanguage(ObjectNode textPerLanguage) {
    return Stream.concat(
            LANGUAGES_BY_PREFERENCE.stream().map(textPerLanguage::get).filter(Objects::nonNull),
            textPerLanguage.properties().stream().map(Entry::getValue))
        .findFirst()
        .orElseGet(NullNode::getInstance);
  }

  private static boolean isContext(Entry<String, JsonValue> property) {
    return CONTEXT_KEYWORD.equals(property.getKey());
  }

  private static boolean isEmptyGraph(Entry<String, JsonValue> property) {
    return GRAPH_KEYWORD.equals(property.getKey()) && property.getValue().asJsonArray().isEmpty();
  }
}
