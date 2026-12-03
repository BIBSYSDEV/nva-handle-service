package no.sikt.nva.approvals.index;

import static no.sikt.nva.approvals.index.SourceMappings.CTIS_CLINICAL_TRIAL;
import static no.sikt.nva.approvals.utils.TestUtils.randomCustomerIdentifier;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import no.sikt.nva.approvals.domain.IdentifierPolicy;
import no.sikt.nva.approvals.domain.NoAuthentication;
import no.sikt.nva.approvals.domain.SourceConfig;
import no.unit.nva.identifiers.CustomerIdentifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SourceMappingsTest {

  private static final URI BASE_URI = URI.create("https://api.example.org/trials/");
  private static final URI SOURCE = URI.create("https://api.example.org/trials/1");
  private static final CustomerIdentifier CUSTOMER = randomCustomerIdentifier();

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

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://api.legemiddelverket.no/ctis/context/clinical-trial.json",
        "https://st-api.legemiddelverket.no/ctis/context/clinical-trial.json"
      })
  void shouldLoadOwnContextForAnyContextTheSourceReferences(String context) {
    var mapping = SourceMappings.named(CTIS_CLINICAL_TRIAL).orElseThrow();

    assertSame(mapping.contextDocument(), mapping.loadContext(URI.create(context), null));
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
}
