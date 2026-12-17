package no.sikt.nva.approvals.rest;

import static no.sikt.nva.approvals.index.SourceViewGenerator.CURRENT_VIEW_VERSION;
import static no.sikt.nva.approvals.utils.JsonLdTestUtils.APPROVAL_ONTOLOGY_NAMESPACE;
import static no.sikt.nva.approvals.utils.JsonLdTestUtils.expandWithServedContext;
import static no.sikt.nva.approvals.utils.TestUtils.randomCustomerIdentifier;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshotWithContent;
import static nva.commons.core.ioutils.IoUtils.stringFromResources;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.apicatalog.jsonld.JsonLdError;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.IdentifierPolicy;
import no.sikt.nva.approvals.domain.NoAuthentication;
import no.sikt.nva.approvals.domain.SourceConfig;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.domain.SourceViewService;
import no.sikt.nva.approvals.domain.StoredSourceView;
import no.sikt.nva.approvals.domain.ViewStatus;
import no.sikt.nva.approvals.index.SourceMappingResolver;
import no.sikt.nva.approvals.index.SourceViewGenerator;
import no.unit.nva.commons.json.JsonUtils;
import no.unit.nva.stubs.FakeContext;
import no.unit.nva.testutils.HandlerRequestBuilder;
import nva.commons.apigateway.GatewayResponse;
import nva.commons.core.Environment;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ViewContextExpansionTest {

  private static final String SCHEMA = "https://schema.org/";
  private static final String CTIS_CLINICAL_TRIAL_MAPPING = "ctis-clinical-trial";
  private static final String UNKNOWN_MAPPING = "unknown-mapping";
  private static final String REK_MAPPING = "rek-approval";
  private static final String REK_FILE = "rek-approval.json";
  private static final String NVA_PUBLICATION = "https://nva.sikt.no/ontology/publication#";
  private static final String PROV_WAS_DERIVED_FROM = "http://www.w3.org/ns/prov#wasDerivedFrom";
  private static final String PROV_AGENT = "http://www.w3.org/ns/prov#agent";
  private static final String ID_KEYWORD = "@id";
  private static final String TYPE_KEYWORD = "@type";
  private static final String CONTEXT_KEYWORD = "@context";
  private static final String VALUE_KEYWORD = "@value";
  private static final String ONTOLOGY_FILE = "ontology/approval-ontology-1.0.0.ttl";
  private static final boolean NOT_UNDER_EVENT = false;
  private static final String JSON_LD_MEDIA_TYPE = "application/ld+json";
  private static final String CLINICAL_TRIAL_FILE = "clinical-trial.json";
  private static final String APPROVAL_ID_PATH_PARAMETER = "approvalId";
  private static final Instant SAVED = Instant.parse("2026-11-20T10:00:00Z");
  private static final String UNMAPPED_SOURCE =
      """
      {"@context": "https://example.org/context.json", "identifier": "Unmapped identifier",
       "title": "Unmapped title"}\
      """;
  private static String viewDocument;
  private static String basicViewDocument;
  private static String removedBasicViewDocument;
  private static String removedViewDocument;
  private static String rekViewDocument;

  @BeforeAll
  static void fetchViewsOfClinicalTrialAndUnmappedSource() throws Exception {
    viewDocument =
        viewDocumentOf(
            stringFromResources(Path.of(CLINICAL_TRIAL_FILE)),
            CTIS_CLINICAL_TRIAL_MAPPING,
            ViewStatus.LIVE);
    basicViewDocument = viewDocumentOf(UNMAPPED_SOURCE, UNKNOWN_MAPPING, ViewStatus.LIVE);
    removedBasicViewDocument = viewDocumentOf(UNMAPPED_SOURCE, UNKNOWN_MAPPING, ViewStatus.REMOVED);
    removedViewDocument =
        viewDocumentOf(
            stringFromResources(Path.of(CLINICAL_TRIAL_FILE)),
            CTIS_CLINICAL_TRIAL_MAPPING,
            ViewStatus.REMOVED);
    rekViewDocument =
        viewDocumentOf(stringFromResources(Path.of(REK_FILE)), REK_MAPPING, ViewStatus.LIVE);
  }

  @Test
  void shouldLinkProjectManagerToPersonAndOrganization() throws IOException, JsonLdError {
    var projectManager =
        firstNode(expandWithServedContext(rekViewDocument), ontology("participant"));
    var agentTypes =
        projectManager.getJsonArray(PROV_AGENT).stream()
            .map(agent -> agent.asJsonObject().getJsonArray(TYPE_KEYWORD).getString(0))
            .toList();

    assertEquals(
        ontology("ProjectManager"), projectManager.getJsonArray(TYPE_KEYWORD).getString(0));
    assertThat(agentTypes, containsInAnyOrder(nva("Person"), nva("Organization")));
  }

  @Test
  void shouldExpandBasicViewFieldsAsIdentifierAndName() throws IOException, JsonLdError {
    var view = expandWithServedContext(basicViewDocument);

    assertThat(
        view.keySet(),
        containsInAnyOrder(
            ID_KEYWORD, TYPE_KEYWORD, PROV_WAS_DERIVED_FROM, schema("identifier"), schema("name")));
    assertEquals(ontology("BasicSourceView"), view.getJsonArray(TYPE_KEYWORD).getString(0));
  }

  @Test
  void shouldExpandViewFieldsWithoutApprovalMeanings() throws IOException, JsonLdError {
    var view = expandWithServedContext(viewDocument);

    assertThat(
        view.keySet(),
        containsInAnyOrder(
            ID_KEYWORD,
            TYPE_KEYWORD,
            PROV_WAS_DERIVED_FROM,
            schema("identifier"),
            schema("name"),
            schema("dateModified"),
            ontology("regionStatus"),
            ontology("event"),
            schema("sponsor"),
            ontology("trialSite"),
            ontology("participant")));
  }

  @Test
  void shouldExpandSponsorNameAsNameAndNotAsIdentifierNamespace() throws IOException, JsonLdError {
    var sponsor = firstNode(expandWithServedContext(viewDocument), schema("sponsor"));

    assertThat(sponsor.keySet(), containsInAnyOrder(TYPE_KEYWORD, schema("name")));
  }

  @Test
  void shouldExpandInvestigatorTitleAsHonorificPrefix() throws IOException, JsonLdError {
    var trialSite = firstNode(expandWithServedContext(viewDocument), ontology("trialSite"));
    var investigator = firstNode(trialSite, ontology("investigator"));

    assertThat(
        investigator.keySet(),
        containsInAnyOrder(
            TYPE_KEYWORD,
            PROV_AGENT,
            schema("honorificPrefix"),
            schema("givenName"),
            schema("familyName"),
            ontology("department")));
  }

  @Test
  void shouldLinkTrialSiteAndInvestigatorToTheirAgents() throws IOException, JsonLdError {
    var trialSite = firstNode(expandWithServedContext(viewDocument), ontology("trialSite"));
    var organization = firstNode(trialSite, PROV_AGENT);
    var person = firstNode(firstNode(trialSite, ontology("investigator")), PROV_AGENT);

    assertEquals(nva("Organization"), organization.getJsonArray(TYPE_KEYWORD).getString(0));
    assertEquals(nva("Person"), person.getJsonArray(TYPE_KEYWORD).getString(0));
  }

  @Test
  void shouldExpandStatusAsRegionAndStatus() throws IOException, JsonLdError {
    var status = firstNode(expandWithServedContext(viewDocument), ontology("regionStatus"));

    assertThat(
        status.keySet(), containsInAnyOrder(TYPE_KEYWORD, ontology("region"), ontology("status")));
  }

  @Test
  void shouldExpandStatusOfRemovedViewAsViewStatus() throws IOException, JsonLdError {
    var view = expandWithServedContext(removedViewDocument);

    assertEquals("Removed", viewStatusOf(view));
  }

  @Test
  void shouldExpandStatusOfRemovedBasicViewAsViewStatus() throws IOException, JsonLdError {
    var view = expandWithServedContext(removedBasicViewDocument);

    assertEquals("Removed", viewStatusOf(view));
  }

  private static String viewStatusOf(JsonObject view) {
    return firstNode(view, ontology("viewStatus")).getString(VALUE_KEYWORD);
  }

  @Test
  void shouldDeclareEveryApprovalTermOfTheViewsInTheOntology() throws IOException, JsonLdError {
    var ontology = stringFromResources(Path.of(ONTOLOGY_FILE));

    var undeclaredTerms =
        Stream.of(
                approvalTerms(expandWithServedContext(viewDocument), NOT_UNDER_EVENT),
                approvalTerms(expandWithServedContext(rekViewDocument), NOT_UNDER_EVENT),
                approvalTerms(expandWithServedContext(basicViewDocument), NOT_UNDER_EVENT),
                approvalTerms(expandWithServedContext(removedViewDocument), NOT_UNDER_EVENT))
            .flatMap(Function.identity())
            .map(ViewContextExpansionTest::localName)
            .distinct()
            .filter(term -> !ontology.contains(":%s a ".formatted(term)))
            .toList();

    assertThat(undeclaredTerms, is(empty()));
  }

  private static Stream<String> approvalTerms(JsonValue value, boolean underEvent) {
    return switch (value) {
      case JsonObject node -> approvalTermsOfNode(node, underEvent);
      case JsonArray values -> values.stream().flatMap(item -> approvalTerms(item, underEvent));
      default -> Stream.empty();
    };
  }

  private static Stream<String> approvalTermsOfNode(JsonObject node, boolean underEvent) {
    if (node.containsKey(VALUE_KEYWORD)) {
      return Stream.empty();
    }
    var properties = node.keySet().stream().filter(ViewContextExpansionTest::isApprovalTerm);
    var types = underEvent ? Stream.<String>empty() : approvalTypesOf(node);
    var nested =
        node.entrySet().stream()
            .flatMap(entry -> approvalTerms(entry.getValue(), isEvent(entry.getKey())));
    return Stream.of(properties, types, nested).flatMap(Function.identity());
  }

  private static Stream<String> approvalTypesOf(JsonObject node) {
    return node.containsKey(TYPE_KEYWORD)
        ? node.getJsonArray(TYPE_KEYWORD).getValuesAs(JsonString.class).stream()
            .map(JsonString::getString)
            .filter(ViewContextExpansionTest::isApprovalTerm)
        : Stream.empty();
  }

  private static boolean isEvent(String property) {
    return ontology("event").equals(property);
  }

  private static boolean isApprovalTerm(String iri) {
    return iri.startsWith(APPROVAL_ONTOLOGY_NAMESPACE);
  }

  private static String localName(String iri) {
    return iri.substring(APPROVAL_ONTOLOGY_NAMESPACE.length());
  }

  private static String viewDocumentOf(String sourceBody, String mapping, ViewStatus status)
      throws Exception {
    var snapshot =
        randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, sourceBody));
    var storedView =
        new StoredSourceView(
            snapshot.approvalIdentifier(),
            snapshot.identifier(),
            CURRENT_VIEW_VERSION,
            viewGenerator(snapshot, mapping).generate(snapshot, randomCustomerIdentifier()),
            status,
            SAVED,
            SAVED);
    return withoutContext(fetchView(storedView));
  }

  private static SourceViewGenerator viewGenerator(SourceSnapshot snapshot, String mapping) {
    var sourceConfig = new SourceConfig(snapshot.source(), new NoAuthentication(), mapping);
    var policy = new IdentifierPolicy(Set.of(), List.of(sourceConfig));
    return new SourceViewGenerator(
        SourceMappingResolver.fromIdentifierPolicies(customerIdentifier -> policy));
  }

  private static String fetchView(StoredSourceView storedView) throws IOException {
    var sourceViewService = mock(SourceViewService.class);
    when(sourceViewService.fetchStoredView(storedView.approvalIdentifier()))
        .thenReturn(Optional.of(storedView));
    var output = new ByteArrayOutputStream();
    new FetchApprovalViewHandler(sourceViewService, new Environment())
        .handleRequest(request(storedView.approvalIdentifier()), output, new FakeContext());
    return GatewayResponse.fromOutputStream(output, String.class).getBody();
  }

  private static InputStream request(UUID approvalIdentifier) throws IOException {
    return new HandlerRequestBuilder<Void>(JsonUtils.dtoObjectMapper)
        .withPathParameters(Map.of(APPROVAL_ID_PATH_PARAMETER, approvalIdentifier.toString()))
        .build();
  }

  private static String withoutContext(String body) throws IOException {
    var view = (ObjectNode) JsonUtils.dtoObjectMapper.readTree(body);
    view.remove(CONTEXT_KEYWORD);
    return view.toString();
  }

  private static JsonObject firstNode(JsonObject node, String property) {
    return node.getJsonArray(property).getJsonObject(0);
  }

  private static String nva(String term) {
    return "%s%s".formatted(NVA_PUBLICATION, term);
  }

  private static String schema(String term) {
    return "%s%s".formatted(SCHEMA, term);
  }

  private static String ontology(String term) {
    return "%s%s".formatted(APPROVAL_ONTOLOGY_NAMESPACE, term);
  }
}
