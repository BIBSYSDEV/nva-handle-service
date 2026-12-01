package no.sikt.nva.approvals.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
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
        {"@context": "http://schema.org/", "name": "Plain http schema.org"}\
        """,
        """
        {"@context": {"@vocab": "http://schema.org/"}, "name": "Plain http schema.org"}\
        """,
        """
        {"@context": "https://schema.org", "identifier": {"@type": "PropertyValue"}}\
        """,
        """
        {"@context": "https://schema.org", "@graph": [
          {"@type": "Person", "name": "A person", "identifier": "person-1"},
          {"@type": "MedicalTrial", "name": "A trial", "identifier": "trial-1"}]}\
        """,
        "not json"
      })
  void shouldNotReadValuesOutsideSingleSchemaOrgRootNode(String body) {
    assertTrue(SchemaOrgReader.name(body).isEmpty());
    assertTrue(SchemaOrgReader.identifier(body).isEmpty());
  }
}
