package no.sikt.nva.approvals.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class FallbackSourceReaderTest {

  private static final String EXPECTED_TITLE = "Expected title";

  @ParameterizedTest
  @ValueSource(
      strings = {
        """
        {"name": "Name", "publicTitle": "Public title", "title": "Expected title"}\
        """,
        """
        {"name": "Name", "publicTitle": "Expected title"}\
        """,
        """
        {"name": "Expected title", "description": "Description"}\
        """,
        """
        {"title": "", "publicTitle": "Expected title"}\
        """
      })
  void shouldReadTitleByPropertyPriority(String body) {
    assertEquals(Optional.of(EXPECTED_TITLE), FallbackSourceReader.title(body));
  }

  @Test
  void shouldReadFirstTitleSuffixPropertyInSourceOrderWhenSeveralMatch() {
    var body =
        """
        {"scientificTitle": "Expected title", "publicTitle": "Public title"}\
        """;

    assertEquals(Optional.of(EXPECTED_TITLE), FallbackSourceReader.title(body));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        """
        {"description": "Description"}\
        """,
        """
        {"title": {"value": "Nested title"}}\
        """,
        """
        [{"title": "Title in array"}]\
        """,
        "not json"
      })
  void shouldNotReadTitleWithoutTopLevelTitleProperty(String body) {
    assertTrue(FallbackSourceReader.title(body).isEmpty());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"identifier\": \"2023-510166-27-01\"}|2023-510166-27-01",
        "{\"identifier\": 12345}|12345"
      })
  void shouldReadTextOrNumberIdentifier(String body, String expectedIdentifier) {
    assertEquals(Optional.of(expectedIdentifier), FallbackSourceReader.identifier(body));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"title\": \"No identifier\"}",
        "{\"identifier\": \" \"}",
        "{\"identifier\": {\"value\": \"Nested identifier\"}}",
        "{\"identifier\": [\"First identifier\"]}"
      })
  void shouldNotReadMissingBlankOrStructuredIdentifier(String body) {
    assertTrue(FallbackSourceReader.identifier(body).isEmpty());
  }

  @Test
  void shouldPreferSchemaOrgValuesOverPropertyNames() {
    var body =
        """
        {"@context": "https://schema.org", "name": "Schema.org name",
         "title": "Heuristic title", "identifier": "schema-org-identifier"}\
        """;

    assertEquals(Optional.of("Schema.org name"), FallbackSourceReader.title(body));
    assertEquals(Optional.of("schema-org-identifier"), FallbackSourceReader.identifier(body));
  }

  @Test
  void shouldUsePropertyNamesWhenSchemaOrgSourceHasNoName() {
    var body =
        """
        {"@context": "https://schema.org", "title": "Expected title"}\
        """;

    assertEquals(Optional.of(EXPECTED_TITLE), FallbackSourceReader.title(body));
  }
}
