package no.sikt.nva.approvals.index;

import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.function.Predicate;
import nva.commons.core.StringUtils;

final class FallbackSourceReader {

  private static final String TITLE_PROPERTY = "title";
  private static final String TITLE_SUFFIX = "Title";
  private static final String NAME_PROPERTY = "name";
  private static final List<Predicate<String>> TITLE_PROPERTIES_BY_PRIORITY =
      List.of(
          TITLE_PROPERTY::equals,
          propertyName -> propertyName.endsWith(TITLE_SUFFIX),
          NAME_PROPERTY::equals);

  private final SourceDocument document;

  FallbackSourceReader(SourceDocument document) {
    this.document = document;
  }

  Optional<String> title() {
    var textProperties = topLevelTextProperties();
    return TITLE_PROPERTIES_BY_PRIORITY.stream()
        .flatMap(
            isTitleProperty ->
                textProperties.stream().filter(property -> isTitleProperty.test(property.getKey())))
        .map(Entry::getValue)
        .findFirst();
  }

  private List<Entry<String, String>> topLevelTextProperties() {
    return document.json().properties().stream()
        .filter(property -> property.getValue().isTextual())
        .filter(property -> StringUtils.isNotBlank(property.getValue().textValue()))
        .map(property -> Map.entry(property.getKey(), property.getValue().textValue()))
        .toList();
  }
}
