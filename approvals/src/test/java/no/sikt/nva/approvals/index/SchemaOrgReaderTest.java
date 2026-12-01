package no.sikt.nva.approvals.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        {"@context": "http://schema.org/", "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """,
        """
        {"@context": {"@vocab": "https://schema.org/"}, "@type": "MedicalTrial",
         "name": "A study of diabetes", "identifier": "2023-510166-27-01"}\
        """
      })
  void shouldReadNameAndIdentifierOfSchemaOrgSource(String body) {
    assertEquals(Optional.of(TRIAL_NAME), SchemaOrgReader.name(body));
    assertEquals(Optional.of(TRIAL_IDENTIFIER), SchemaOrgReader.identifier(body));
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
        {"@context": "https://schema.org", "identifier": {"@type": "PropertyValue"}}\
        """,
        "not json"
      })
  void shouldNotReadValuesOutsideSchemaOrg(String body) {
    assertTrue(SchemaOrgReader.name(body).isEmpty());
    assertTrue(SchemaOrgReader.identifier(body).isEmpty());
  }

  @Test
  void shouldPreferSchemaOrgNameOverPropertyNameHeuristic() {
    var body =
        """
        {"@context": "https://schema.org", "name": "Schema.org name",
         "title": "Heuristic title"}\
        """;

    assertEquals(Optional.of("Schema.org name"), FallbackSourceReader.title(body));
  }
}
