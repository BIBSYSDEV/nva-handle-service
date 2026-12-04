package no.sikt.nva.approvals.index;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.json.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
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

  private final SourceDocument document;
  private final Optional<JsonObject> schemaOrgRootNode;

  FallbackSourceReader(SourceDocument document) {
    this.document = document;
    this.schemaOrgRootNode = SchemaOrgReader.rootNode(document);
  }

  Optional<String> title() {
    return schemaOrgRootNode.flatMap(SchemaOrgReader::name).or(this::titleByPropertyName);
  }

  Optional<String> identifier() {
    return schemaOrgRootNode
        .flatMap(SchemaOrgReader::identifier)
        .or(this::identifierByPropertyName);
  }

  private Optional<String> titleByPropertyName() {
    var textProperties = topLevelTextProperties();
    return TITLE_PROPERTIES_BY_PRIORITY.stream()
        .flatMap(
            isTitleProperty ->
                textProperties.stream().filter(property -> isTitleProperty.test(property.getKey())))
        .map(Entry::getValue)
        .findFirst();
  }

  private Optional<String> identifierByPropertyName() {
    return topLevelProperties()
        .filter(property -> IDENTIFIER_PROPERTY.equals(property.getKey()))
        .map(Entry::getValue)
        .filter(value -> value.isTextual() || value.isNumber())
        .map(JsonNode::asText)
        .filter(StringUtils::isNotBlank)
        .findFirst();
  }

  private List<Entry<String, String>> topLevelTextProperties() {
    return topLevelProperties()
        .filter(property -> property.getValue().isTextual())
        .filter(property -> StringUtils.isNotBlank(property.getValue().textValue()))
        .map(property -> Map.entry(property.getKey(), property.getValue().textValue()))
        .toList();
  }

  private Stream<Entry<String, JsonNode>> topLevelProperties() {
    return document.json().properties().stream();
  }
}
