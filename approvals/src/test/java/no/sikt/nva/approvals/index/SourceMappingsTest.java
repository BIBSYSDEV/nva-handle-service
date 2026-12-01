package no.sikt.nva.approvals.index;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.apicatalog.jsonld.JsonLdError;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SourceMappingsTest {

  private static final String CTIS_BODY =
      """
      {"@context": "https://api.legemiddelverket.no/ctis/context/clinical-trial.json"}\
      """;

  @ParameterizedTest
  @ValueSource(
      strings = {
        CTIS_BODY,
        """
        {"@context": "https://st-api.legemiddelverket.no/ctis/context/clinical-trial.json"}\
        """,
        """
        {"@context": [{"@vocab": "https://example.org/"},
                      "https://api.legemiddelverket.no/ctis/context/clinical-trial.json"]}\
        """
      })
  void shouldFindMappingOfRegisteredContext(String body) {
    assertTrue(SourceMappings.find(body).isPresent());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        """
        {"@context": "https://example.org/context.json"}\
        """,
        """
        {"@context": {"@vocab": "https://api.legemiddelverket.no/ontology#"}}\
        """,
        """
        {"@context": "not a uri"}\
        """,
        """
        {"title": "No context"}\
        """,
        "not json"
      })
  void shouldNotFindMappingOfUnregisteredContext(String body) {
    assertTrue(SourceMappings.find(body).isEmpty());
  }

  @Test
  void shouldRefuseToLoadContextOutsideMapping() {
    var mapping = SourceMappings.find(CTIS_BODY).orElseThrow();
    var unknownContext = URI.create("https://example.org/context.json");

    assertThrows(JsonLdError.class, () -> mapping.loadContext(unknownContext, null));
  }
}
