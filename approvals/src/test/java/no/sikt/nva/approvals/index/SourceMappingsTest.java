package no.sikt.nva.approvals.index;

import static no.sikt.nva.approvals.index.SourceMappings.CTIS_CLINICAL_TRIAL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.apicatalog.jsonld.JsonLdError;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import no.sikt.nva.approvals.domain.IdentifierPolicy;
import no.sikt.nva.approvals.domain.NoAuthentication;
import no.sikt.nva.approvals.domain.SourceConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SourceMappingsTest {

  private static final URI BASE_URI = URI.create("https://api.example.org/trials/");
  private static final URI SOURCE = URI.create("https://api.example.org/trials/1");
  private static final UUID CUSTOMER = UUID.randomUUID();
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

  @Test
  void shouldFindMappingByName() {
    assertEquals(
        Optional.of(CTIS_CLINICAL_TRIAL),
        SourceMappings.named(CTIS_CLINICAL_TRIAL).map(SourceMapping::name));
  }

  @Test
  void shouldNotFindMappingOfUnknownName() {
    assertTrue(SourceMappings.named("unknown-mapping").isEmpty());
  }

  @Test
  void shouldResolveMappingNamedBySourceConfigOfCustomer() {
    var resolver =
        resolverWith(new SourceConfig(BASE_URI, new NoAuthentication(), CTIS_CLINICAL_TRIAL));

    assertEquals(
        Optional.of(CTIS_CLINICAL_TRIAL),
        resolver.resolve(CUSTOMER, SOURCE).map(SourceMapping::name));
  }

  @ParameterizedTest
  @ValueSource(strings = {"unknown-mapping", ""})
  void shouldNotResolveMappingThatIsNotRegistered(String mapping) {
    var resolver = resolverWith(new SourceConfig(BASE_URI, new NoAuthentication(), mapping));

    assertTrue(resolver.resolve(CUSTOMER, SOURCE).isEmpty());
  }

  @Test
  void shouldNotResolveMappingWhenSourceConfigNamesNone() {
    var resolver = resolverWith(new SourceConfig(BASE_URI, new NoAuthentication()));

    assertTrue(resolver.resolve(CUSTOMER, SOURCE).isEmpty());
  }

  @Test
  void shouldNotResolveMappingWhenNoSourceConfigMatchesTheSource() {
    var resolver =
        resolverWith(new SourceConfig(BASE_URI, new NoAuthentication(), CTIS_CLINICAL_TRIAL));

    assertTrue(resolver.resolve(CUSTOMER, URI.create("https://other.example.org/1")).isEmpty());
  }

  private static SourceMappingResolver resolverWith(SourceConfig sourceConfig) {
    var policy = new IdentifierPolicy(Set.of(), List.of(sourceConfig));
    return SourceMappingResolver.fromIdentifierPolicies(customerIdentifier -> policy);
  }

  private static Optional<SourceMapping> find(String body) {
    return SourceMappings.find(SourceDocument.parse(body).orElseThrow());
  }
}
