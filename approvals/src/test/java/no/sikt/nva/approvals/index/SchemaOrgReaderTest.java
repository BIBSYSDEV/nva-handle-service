package no.sikt.nva.approvals.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.json.JsonObject;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SchemaOrgReaderTest {

  private static final String TRIAL_NAME = "A study of diabetes";
  private static final String TRIAL_IDENTIFIER = "2023-510166-27-01";

  @ParameterizedTest
  @ValueSource(
      strings = {
        """
        {"@context": "https://schema.org", "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """,
        """
        {"@context": "https://schema.org/", "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """,
        """
        {"@context": {"@vocab": "https://schema.org/"}, "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """,
        """
        {"@context": "http://schema.org", "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """,
        """
        {"@context": {"@vocab": "http://schema.org/"}, "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """,
        """
        {"@context": "https://schema.org/docs/jsonldcontext.json", "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """,
        """
        {"@context": "http://schema.org/docs/jsonldcontext.json", "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """,
        """
        {"@context": "https://schema.org/docs/jsonldcontext.jsonld", "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """
      })
  void shouldReadNameAndIdentifierOfSchemaOrgSource(String body) {
    assertEquals(Optional.of(TRIAL_NAME), name(body));
    assertEquals(Optional.of(TRIAL_IDENTIFIER), identifier(body));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        """
        {"@context": "https://schema.org", "identifier": 12345}\
        """,
        """
        {"@context": "https://schema.org", "identifier": [12345]}\
        """
      })
  void shouldReadNumericIdentifierOfSchemaOrgSource(String body) {
    assertEquals(Optional.of("12345"), identifier(body));
  }

  @Test
  void shouldPreferHttpsSchemaOrgValueWhenBothNamespacesAreUsed() {
    var body =
        """
        {"@context": {"@vocab": "http://schema.org/"}, "name": "http name",
         "https://schema.org/name": "https name"}\
        """;

    assertEquals(Optional.of("https name"), name(body));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        """
        {"@context": "https://example.org/context.json", "name": "Unknown vocabulary"}\
        """,
        """
        {"name": "No context"}\
        """,
        """
        {"@context": ["https://schema.org", "https://example.org/extra.json"],
         "name": "Schema.org mixed with an unknown context"}\
        """,
        """
        {"@context": "https://schema.org", "identifier": {"@type": "PropertyValue"}}\
        """,
        """
        {"@context": "https://schema.org", "@graph": [
          {"@type": "Person", "name": "A person", "identifier": "person-1"},
          {"@type": "MedicalTrial", "name": "A trial", "identifier": "trial-1"}]}\
        """
      })
  void shouldNotReadValuesOutsideSingleSchemaOrgRootNode(String body) {
    assertTrue(name(body).isEmpty());
    assertTrue(identifier(body).isEmpty());
  }

  private static Optional<String> name(String body) {
    return rootNode(body).flatMap(SchemaOrgReader::name);
  }

  private static Optional<String> identifier(String body) {
    return rootNode(body).flatMap(SchemaOrgReader::identifier);
  }

  private static Optional<JsonObject> rootNode(String body) {
    return SchemaOrgReader.rootNode(SourceDocument.parse(body).orElseThrow());
  }
}
