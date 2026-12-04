package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.apicatalog.jsonld.JsonLd;
import com.apicatalog.jsonld.JsonLdError;
import com.apicatalog.jsonld.JsonLdErrorCode;
import com.apicatalog.jsonld.document.Document;
import com.apicatalog.jsonld.document.JsonDocument;
import jakarta.json.JsonArray;
import jakarta.json.JsonNumber;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.io.StringReader;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import nva.commons.core.StringUtils;
import nva.commons.core.ioutils.IoUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class SchemaOrgReader {

  private static final List<String> SCHEMA_ORG_NAMESPACES_BY_PREFERENCE =
      List.of("https://schema.org/", "http://schema.org/");
  private static final List<String> PUBLISHED_CONTEXT_PATHS =
      List.of("docs/jsonldcontext.json", "docs/jsonldcontext.jsonld");
  private static final String EXPANSION_FAILED_MESSAGE =
      "Source is not read as schema.org, its JSON-LD could not be expanded: {}";
  private static final Logger LOGGER = LoggerFactory.getLogger(SchemaOrgReader.class);
  private static final String NAME_PROPERTY = "name";
  private static final String IDENTIFIER_PROPERTY = "identifier";
  private static final String VALUE_KEYWORD = "@value";
  private static final String NOT_SCHEMA_ORG_MESSAGE = "Only the schema.org context is loaded: %s";
  private static final Document SCHEMA_ORG_CONTEXT =
      attempt(
              () ->
                  JsonDocument.of(
                      new StringReader("{\"@context\": {\"@vocab\": \"https://schema.org/\"}}")))
          .orElseThrow();

  private SchemaOrgReader() {}

  static Optional<JsonObject> rootNode(SourceDocument document) {
    return expand(document.body()).flatMap(SchemaOrgReader::singleRootNode);
  }

  static Optional<String> name(JsonObject rootNode) {
    return firstValueOf(rootNode, NAME_PROPERTY);
  }

  static Optional<String> identifier(JsonObject rootNode) {
    return firstValueOf(rootNode, IDENTIFIER_PROPERTY);
  }

  private static Optional<String> firstValueOf(JsonObject rootNode, String property) {
    return valuesOf(rootNode, property).filter(StringUtils::isNotBlank).findFirst();
  }

  private static Optional<JsonObject> singleRootNode(JsonArray expanded) {
    var nodes = nodes(expanded).toList();
    return nodes.size() == 1 ? Optional.of(nodes.getFirst()) : Optional.empty();
  }

  private static Optional<JsonArray> expand(String body) {
    return attempt(
            () ->
                JsonLd.expand(JsonDocument.of(IoUtils.stringToStream(body)))
                    .loader((context, _) -> loadSchemaOrgContext(context))
                    .get())
        .toOptional(
            failure -> LOGGER.debug(EXPANSION_FAILED_MESSAGE, failure.getException().getMessage()));
  }

  private static Stream<JsonObject> nodes(JsonArray expanded) {
    return expanded.stream()
        .filter(value -> value.getValueType() == JsonValue.ValueType.OBJECT)
        .map(JsonValue::asJsonObject);
  }

  private static Stream<String> valuesOf(JsonObject node, String property) {
    return SCHEMA_ORG_NAMESPACES_BY_PREFERENCE.stream()
        .flatMap(namespace -> Optional.ofNullable(node.getJsonArray(namespace + property)).stream())
        .flatMap(JsonArray::stream)
        .filter(value -> value.getValueType() == JsonValue.ValueType.OBJECT)
        .map(value -> value.asJsonObject().get(VALUE_KEYWORD))
        .flatMap(SchemaOrgReader::literalText);
  }

  private static Stream<String> literalText(JsonValue literal) {
    return switch (literal) {
      case JsonString text -> Stream.of(text.getString());
      case JsonNumber number -> Stream.of(number.toString());
      case null, default -> Stream.empty();
    };
  }

  private static Document loadSchemaOrgContext(URI context) throws JsonLdError {
    if (isSchemaOrg(context)) {
      return SCHEMA_ORG_CONTEXT;
    }
    throw new JsonLdError(
        JsonLdErrorCode.LOADING_DOCUMENT_FAILED, NOT_SCHEMA_ORG_MESSAGE.formatted(context));
  }

  private static boolean isSchemaOrg(URI context) {
    var withSlash = context.toString().endsWith("/") ? context.toString() : context + "/";
    return SCHEMA_ORG_NAMESPACES_BY_PREFERENCE.stream()
        .anyMatch(
            namespace ->
                namespace.equals(withSlash)
                    || PUBLISHED_CONTEXT_PATHS.stream()
                        .anyMatch(path -> (namespace + path).equals(context.toString())));
  }
}
