package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import no.unit.nva.commons.json.JsonUtils;
import nva.commons.core.StringUtils;

final class FallbackSourceReader {

  private static final String TITLE_PROPERTY = "title";
  private static final String TITLE_SUFFIX = "Title";
  private static final String NAME_PROPERTY = "name";
  private static final String IDENTIFIER_PROPERTY = "identifier";
  private static final List<Predicate<String>> TITLE_PROPERTIES_BY_PRIORITY =
      List.of(
          TITLE_PROPERTY::equals,
          propertyName -> propertyName.endsWith(TITLE_SUFFIX),
          NAME_PROPERTY::equals);

  private FallbackSourceReader() {}

  static Optional<String> title(String body) {
    return SchemaOrgReader.name(body).or(() -> titleByPropertyName(body));
  }

  static Optional<String> identifier(String body) {
    return SchemaOrgReader.identifier(body).or(() -> identifierByPropertyName(body));
  }

  private static Optional<String> titleByPropertyName(String body) {
    var textProperties = topLevelTextProperties(body);
    return TITLE_PROPERTIES_BY_PRIORITY.stream()
        .flatMap(
            isTitleProperty ->
                textProperties.stream().filter(property -> isTitleProperty.test(property.getKey())))
        .map(Entry::getValue)
        .findFirst();
  }

  private static Optional<String> identifierByPropertyName(String body) {
    return topLevelProperties(body)
        .filter(property -> IDENTIFIER_PROPERTY.equals(property.getKey()))
        .map(Entry::getValue)
        .filter(value -> value.isTextual() || value.isNumber())
        .map(JsonNode::asText)
        .filter(StringUtils::isNotBlank)
        .findFirst();
  }

  private static List<Entry<String, String>> topLevelTextProperties(String body) {
    return topLevelProperties(body)
        .filter(property -> property.getValue().isTextual())
        .filter(property -> StringUtils.isNotBlank(property.getValue().textValue()))
        .map(property -> Map.entry(property.getKey(), property.getValue().textValue()))
        .toList();
  }

  private static Stream<Entry<String, JsonNode>> topLevelProperties(String body) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readTree(body)).toOptional().stream()
        .filter(JsonNode::isObject)
        .flatMap(json -> json.properties().stream());
  }
}
