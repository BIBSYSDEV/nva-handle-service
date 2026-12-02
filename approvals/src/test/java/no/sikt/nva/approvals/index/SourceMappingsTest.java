package no.sikt.nva.approvals.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.apicatalog.jsonld.JsonLdError;
import java.net.URI;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SourceMappingsTest {

  private static final URI CTIS_CONTEXT =
      URI.create("https://api.legemiddelverket.no/ctis/context/clinical-trial.json");
  private static final URI CTIS_STAGING_CONTEXT =
      URI.create("https://st-api.legemiddelverket.no/ctis/context/clinical-trial.json");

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
    var mapping = find(body).orElseThrow();

    assertEquals(Set.of(CTIS_CONTEXT, CTIS_STAGING_CONTEXT), mapping.contexts());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://api.legemiddelverket.no/ctis/context/clinical-trial.json",
        "https://st-api.legemiddelverket.no/ctis/context/clinical-trial.json"
      })
  void shouldLoadOwnContextForEveryContextUriOfMapping(String context) throws JsonLdError {
    var mapping = find(CTIS_BODY).orElseThrow();

    assertSame(mapping.contextDocument(), mapping.loadContext(URI.create(context), null));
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
        {"@context": ["https://api.legemiddelverket.no/ctis/context/clinical-trial.json",
                      "https://example.org/context.json"]}\
        """,
        """
        {"title": "No context"}\
        """
      })
  void shouldNotFindMappingOfUnregisteredContext(String body) {
    assertTrue(find(body).isEmpty());
  }

  @Test
  void shouldRefuseToLoadContextOutsideMapping() {
    var mapping = find(CTIS_BODY).orElseThrow();
    var unknownContext = URI.create("https://example.org/context.json");

    assertThrows(JsonLdError.class, () -> mapping.loadContext(unknownContext, null));
  }

  private static Optional<SourceMapping> find(String body) {
    return SourceMappings.find(SourceDocument.parse(body).orElseThrow());
  }
}
