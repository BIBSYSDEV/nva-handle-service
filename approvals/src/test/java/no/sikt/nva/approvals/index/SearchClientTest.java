package no.sikt.nva.approvals.index;

import static java.util.UUID.randomUUID;
import static no.sikt.nva.approvals.utils.TestUtils.randomApproval;
import static no.sikt.nva.approvals.utils.TestUtils.randomHandle;
import static no.sikt.nva.approvals.utils.TestUtils.randomOrganizationIdentifier;
import static no.sikt.nva.approvals.utils.TestUtils.randomPersonIdentifier;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static no.unit.nva.testutils.RandomDataGenerator.randomUri;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import no.sikt.nva.approvals.domain.Handle;
import no.sikt.nva.approvals.domain.NamedIdentifier;
import no.sikt.nva.approvals.index.IndexDocument.Identifier;
import no.sikt.nva.approvals.index.IndexDocument.Organization;
import no.sikt.nva.approvals.index.IndexDocument.Person;
import no.sikt.nva.approvals.index.IndexFraming.SourceOrganization;
import no.sikt.nva.approvals.index.IndexFraming.SourcePerson;
import nva.commons.core.StringUtils;
import nva.commons.core.paths.UriWrapper;
import org.apache.hc.core5.http.HttpHost;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch.core.GetRequest;
import org.opensearch.client.opensearch.core.search.Hit;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5Transport;
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder;
import org.opensearch.testcontainers.OpenSearchContainer;
import org.testcontainers.utility.DockerImageName;

class SearchClientTest {

  private static final DockerImageName OPEN_SEARCH_IMAGE =
      DockerImageName.parse("opensearchproject/opensearch:3.5.0");
  private static final String INDEX_NAME = "approvals";
  private static final String UNREACHABLE_HOST = "http://localhost:1";
  private static final String UNMAPPED_FIELD = "unmappedField";
  private static final char TYPO = 'x';
  private static final char ALTERNATIVE_TYPO = 'y';
  private static final String SHARED_LAST_NAME = "Nordmann";
  private static final String IDENTIFIER_FIELD = "identifier";
  private static final String HANDLE_HOST = "https://hdl.handle.net";
  private static final String PATH_SEPARATOR = "/";
  private static final String HANDLE_PREFIX = "11250.1";
  private static final String HANDLE_SUFFIX = "39092328";
  private static final String PRECEDING_HANDLE_SUFFIX = "39092327";
  private static final String FOLLOWING_HANDLE_SUFFIX = "39092329";
  private static final int WORDS_IN_LONG_TITLE = 50;
  private static final IndexDocument SEARCHABLE_DOCUMENT = randomIndexDocument();
  private static final IndexDocument SECOND_DOCUMENT = randomIndexDocument();
  private static final OpenSearchContainer<?> CONTAINER =
      new OpenSearchContainer<>(OPEN_SEARCH_IMAGE);

  private static String searchableIndexName;
  private static ApacheHttpClient5Transport transport;
  private static OpenSearchClient openSearchClient;
  private static SearchClient searchClient;

  @BeforeAll
  static void startContainer() throws IOException {
    CONTAINER.start();
    transport = transport(CONTAINER.getHttpHostAddress());
    openSearchClient = new OpenSearchClient(transport);
    searchClient = new SearchClient(openSearchClient, INDEX_NAME);
    searchableIndexName = randomIndexName();
    var client = searchClient(searchableIndexName);
    client.createIndex();
    client.index(List.of(SEARCHABLE_DOCUMENT, SECOND_DOCUMENT));
    refresh(searchableIndexName);
  }

  @AfterAll
  static void stopContainer() throws IOException {
    transport.close();
    CONTAINER.stop();
  }

  @Test
  void shouldIndexEveryDocumentInBatch() throws IOException {
    var first = randomIndexDocument();
    var second = randomIndexDocument();

    searchClient.index(List.of(first, second));

    assertEquals(
        List.of(first, second),
        List.of(getIndexedDocument(first.identifier()), getIndexedDocument(second.identifier())));
  }

  @Test
  void shouldNotReturnIdentifierOfNonIndexedDocument() throws IOException {
    var indexName = randomIndexName();
    createIndexRejectingIdentifier(indexName);
    var document = randomIndexDocument();

    assertEquals(Set.of(), searchClient(indexName).index(List.of(document)));
  }

  @Test
  void shouldReturnIdentifiersOfIndexedDocuments() {
    var document = randomIndexDocument();

    assertEquals(Set.of(document.identifier()), searchClient.index(List.of(document)));
  }

  @Test
  void shouldNameIndexInEveryBulkAction() {
    var first = randomIndexDocument();
    var second = randomIndexDocument();

    var request = searchClient.createBulkRequest(List.of(first, second));

    assertEquals(
        List.of(INDEX_NAME, INDEX_NAME),
        request.operations().stream().map(operation -> operation.index().index()).toList());
  }

  @Test
  void shouldDeleteIndexedDocument() throws IOException {
    var document = randomIndexDocument();
    searchClient.index(List.of(document));

    searchClient.delete(Set.of(document.identifier()));

    assertNull(getIndexedDocument(document.identifier()));
  }

  @Test
  void shouldReturnIdentifiersOfDeletedDocuments() {
    var document = randomIndexDocument();
    searchClient.index(List.of(document));

    assertEquals(Set.of(document.identifier()), searchClient.delete(Set.of(document.identifier())));
  }

  @Test
  void shouldReturnIdentifierWhenDeletingDocumentThatIsNotIndexed() {
    var client = searchClient(randomIndexName());
    client.createIndex();
    var identifier = UUID.randomUUID();

    assertEquals(Set.of(identifier), client.delete(Set.of(identifier)));
  }

  @Test
  void shouldThrowSearchClientExceptionWhenDeletingDocumentsFails() throws IOException {
    try (var unreachableTransport = transport(UNREACHABLE_HOST)) {
      var client = new SearchClient(new OpenSearchClient(unreachableTransport), INDEX_NAME);

      assertThrows(SearchClientException.class, () -> client.delete(Set.of(UUID.randomUUID())));
    }
  }

  @Test
  void shouldThrowSearchClientExceptionWhenIndexingFails() throws IOException {
    try (var unreachableTransport = transport(UNREACHABLE_HOST)) {
      var client = new SearchClient(new OpenSearchClient(unreachableTransport), INDEX_NAME);

      assertThrows(SearchClientException.class, () -> client.index(List.of(randomIndexDocument())));
    }
  }

  @Test
  void shouldCreateIndex() throws IOException {
    var indexName = randomIndexName();

    searchClient(indexName).createIndex();

    assertTrue(indexExists(indexName));
  }

  @Test
  void shouldNotFailWhenCreatingIndexThatAlreadyExists() throws IOException {
    var indexName = randomIndexName();
    var client = searchClient(indexName);
    client.createIndex();

    client.createIndex();

    assertTrue(indexExists(indexName));
  }

  @Test
  void shouldDeleteIndex() throws IOException {
    var indexName = randomIndexName();
    var client = searchClient(indexName);
    client.createIndex();

    client.deleteIndex();

    assertFalse(indexExists(indexName));
  }

  @Test
  void shouldThrowSearchClientExceptionWhenSearchingIndexThatDoesNotExist() {
    var client = searchClient(randomIndexName());

    assertThrows(SearchClientException.class, () -> client.search(new Query(randomString())));
  }

  @Test
  void shouldThrowSearchClientExceptionWhenDeletingIndexThatDoesNotExist() {
    var client = searchClient(randomIndexName());

    assertThrows(SearchClientException.class, client::deleteIndex);
  }

  @Test
  void shouldRejectDocumentWithFieldOutsideMappings() {
    var indexName = randomIndexName();
    searchClient(indexName).createIndex();

    assertThrows(
        OpenSearchException.class,
        () -> indexRawDocument(indexName, Map.of(UNMAPPED_FIELD, randomString())));
  }

  @Test
  void shouldReturnAllDocumentsWhenQueryIsBlank() {
    var hits = searchFreeText(StringUtils.EMPTY_STRING);

    assertEquals(2, hits.size());
  }

  @Test
  void shouldFindDocumentByApprovalIdentifier() {
    var approvalIdentifier = SEARCHABLE_DOCUMENT.identifier().toString();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(approvalIdentifier));
  }

  @Test
  void shouldFindDocumentByHandleIdentifier() {
    var handleIdentifier = SEARCHABLE_DOCUMENT.handle();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(handleIdentifier));
  }

  @Test
  void shouldFindDocumentByHandleUri() {
    var handleUri = "https://hdl.handle.net/" + SEARCHABLE_DOCUMENT.handle();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(handleUri));
  }

  @Test
  void shouldFindDocumentByTitle() {
    var title = SEARCHABLE_DOCUMENT.title();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(title));
  }

  @Test
  void shouldFindDocumentByPersonIdentifier() {
    var personIdentifier = person().id().value();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(personIdentifier));
  }

  @Test
  void shouldFindDocumentByPersonUri() {
    var personUri = person().id().toId(randomUri().getHost());

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(personUri.toString()));
  }

  @Test
  void shouldFindDocumentByPersonName() {
    var personName = person().name();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(personName));
  }

  @Test
  void shouldFindDocumentByMisspelledPersonName() {
    var personName = person().name();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(withTypo(personName)));
  }

  private static String withTypo(String value) {
    var replacement = value.charAt(1) == TYPO ? ALTERNATIVE_TYPO : TYPO;
    return value.charAt(0) + String.valueOf(replacement) + value.substring(2);
  }

  @Test
  void shouldFindDocumentByOrganizationIdentifier() {
    var organizationIdentifier = organization().id().value();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(organizationIdentifier));
  }

  @Test
  void shouldFindDocumentByOrganizationUri() {
    var organizationUri = organization().id().toId(randomUri().getHost());

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(organizationUri.toString()));
  }

  @Test
  void shouldFindDocumentByOrganizationName() {
    var organizationName = organization().name();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(organizationName));
  }

  @Test
  void shouldReturnEachDocumentOnceWhenPagingWithCursor() {
    var firstPage = searchPage(null);

    var secondPage = searchPage(SearchCursor.fromSortValues(firstPage.getFirst().sort()));

    var documents =
        Stream.of(firstPage.getFirst().source(), secondPage.getFirst().source())
            .collect(Collectors.toSet());

    assertEquals(Set.of(SEARCHABLE_DOCUMENT, SECOND_DOCUMENT), documents);
  }

  @Test
  void shouldFindDocumentByNamedIdentifierValue() {
    var namedIdentifierValue = namedIdentifier().value();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(namedIdentifierValue));
  }

  @Test
  void shouldFindDocumentByNamedIdentifierName() {
    var namedIdentifierName = namedIdentifier().name();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchFreeText(namedIdentifierName));
  }

  @Test
  void shouldFindDocumentByPersonFilter() {
    var personIdentifier = person().id().value();

    assertEquals(List.of(SEARCHABLE_DOCUMENT), searchByPerson(personIdentifier));
  }

  @Test
  void shouldNotFindDocumentWhenNoPersonMatchesFilter() {
    assertEquals(List.of(), searchByPerson(randomString()));
  }

  @Test
  void shouldFindDocumentByOrganizationFilter() {
    var organizationIdentifier = organization().id().value();

    assertEquals(
        List.of(SEARCHABLE_DOCUMENT),
        searchByFilter(new OrganizationFilter(organizationIdentifier)));
  }

  @Test
  void shouldNotFindDocumentWhenNoOrganizationMatchesFilter() {
    assertEquals(List.of(), searchByFilter(new OrganizationFilter(randomString())));
  }

  @Test
  void shouldFindDocumentByNamespacedIdentifierFilter() {
    var identifier = namedIdentifier();

    assertEquals(
        List.of(SEARCHABLE_DOCUMENT),
        searchByFilter(new IdentifierFilter(identifier.name(), identifier.value())));
  }

  @Test
  void shouldNotMatchNamespaceAndValueFromDifferentIdentifiers() throws IOException {
    var first = new Identifier(randomString(), randomString());
    var second = new Identifier(randomString(), randomString());
    var indexName = indexWithIdentifiers(first, second);

    var hits = searchIn(indexName, new IdentifierFilter(first.name(), second.value()));

    assertEquals(List.of(), hits);
  }

  @Test
  void shouldFindDocumentByHandleFilter() {
    assertEquals(
        List.of(SEARCHABLE_DOCUMENT),
        searchByFilter(new HandleFilter(SEARCHABLE_DOCUMENT.handle())));
  }

  @Test
  void shouldNotFindDocumentWhenHandleFilterMatchesNoApproval() {
    assertEquals(List.of(), searchByFilter(new HandleFilter(randomHandle().identifier())));
  }

  private static String indexWithIdentifiers(Identifier first, Identifier second)
      throws IOException {
    var indexName = randomIndexName();
    var client = searchClient(indexName);
    client.createIndex();
    client.index(
        List.of(
            IndexDocument.create(
                randomIndexFraming(),
                randomApproval(
                    List.of(
                        new NamedIdentifier(first.name(), first.value()),
                        new NamedIdentifier(second.name(), second.value())),
                    randomUUID()))));
    refresh(indexName);
    return indexName;
  }

  private static List<IndexDocument> searchIn(String indexName, SearchFilter filter) {
    return searchClient(indexName)
        .search(new Query(null, List.of(filter), null, Query.DEFAULT_SIZE))
        .hits()
        .hits()
        .stream()
        .map(Hit::source)
        .toList();
  }

  private static List<IndexDocument> searchByPerson(String person) {
    return searchByFilter(new PersonFilter(person));
  }

  private static List<IndexDocument> searchByFilter(SearchFilter filter) {
    return searchClient(searchableIndexName)
        .search(new Query(null, List.of(filter), null, Query.DEFAULT_SIZE))
        .hits()
        .hits()
        .stream()
        .map(Hit::source)
        .toList();
  }

  private static Person person() {
    return SEARCHABLE_DOCUMENT.persons().iterator().next();
  }

  private static Organization organization() {
    return SEARCHABLE_DOCUMENT.organizations().iterator().next();
  }

  private static Identifier namedIdentifier() {
    return SEARCHABLE_DOCUMENT.display().identifiers().iterator().next();
  }

  private static List<Hit<IndexDocument>> searchPage(String cursor) {
    return searchClient(searchableIndexName)
        .search(new Query(StringUtils.EMPTY_STRING, List.of(), cursor, 1))
        .hits()
        .hits();
  }

  @Test
  void shouldRankExactNameAboveFuzzyMatch() throws IOException {
    var exactName = randomString();
    var exact = documentWithFirstName(exactName);
    var fuzzy = documentWithFirstName(withTypo(exactName));
    var indexName = indexWithDocuments(exact, fuzzy);

    var hits = searchIn(indexName, exactName);

    assertEquals(exact, hits.getFirst());
  }

  @Test
  void shouldRankExactHandleAboveNeighbouringHandles() throws IOException {
    var exact = documentWithHandle(HANDLE_SUFFIX, titleWithManyWords());
    var indexName =
        indexWithDocuments(
            exact,
            documentWithHandle(PRECEDING_HANDLE_SUFFIX, randomString()),
            documentWithHandle(FOLLOWING_HANDLE_SUFFIX, randomString()));

    var hits = searchIn(indexName, HANDLE_HOST + PATH_SEPARATOR + exact.handle());

    assertEquals(exact, hits.getFirst());
  }

  private static IndexDocument documentWithHandle(String suffix, String title) {
    var handle =
        new Handle(
            UriWrapper.fromUri(HANDLE_HOST).addChild(HANDLE_PREFIX).addChild(suffix).getUri());
    return IndexDocument.create(
        new IndexFraming(title, Set.of(), Set.of()), randomApproval(handle));
  }

  private static String titleWithManyWords() {
    return Stream.generate(() -> randomString())
        .limit(WORDS_IN_LONG_TITLE)
        .collect(Collectors.joining(StringUtils.SPACE));
  }

  private static String indexWithDocuments(IndexDocument... documents) throws IOException {
    var indexName = randomIndexName();
    var client = searchClient(indexName);
    client.createIndex();
    client.index(List.of(documents));
    refresh(indexName);
    return indexName;
  }

  private static IndexDocument documentWithFirstName(String firstName) {
    var source =
        new IndexFraming(
            randomString(),
            Set.of(
                new SourcePerson(
                    randomPersonIdentifier().toId(randomString()),
                    firstName,
                    SHARED_LAST_NAME,
                    null)),
            Set.of(
                new SourceOrganization(
                    randomOrganizationIdentifier().toId(randomString()), randomString())));
    return IndexDocument.create(source, randomApproval(randomHandle()));
  }

  private static List<IndexDocument> searchIn(String indexName, String freeText) {
    return searchClient(indexName).search(new Query(freeText)).hits().hits().stream()
        .map(Hit::source)
        .toList();
  }

  private static List<IndexDocument> searchFreeText(String value) {
    return searchClient(searchableIndexName).search(new Query(value)).hits().hits().stream()
        .map(Hit::source)
        .toList();
  }

  private static void refresh(String indexName) throws IOException {
    openSearchClient.indices().refresh(request -> request.index(indexName));
  }

  private static void indexRawDocument(String indexName, Map<String, String> document)
      throws IOException {
    openSearchClient.index(
        request -> request.index(indexName).id(randomUUID().toString()).document(document));
  }

  private static void createIndexRejectingIdentifier(String indexName) throws IOException {
    openSearchClient
        .indices()
        .create(
            request ->
                request
                    .index(indexName)
                    .mappings(
                        mappings ->
                            mappings.properties(
                                IDENTIFIER_FIELD,
                                property -> property.integer(integer -> integer))));
  }

  private static boolean indexExists(String indexName) throws IOException {
    return openSearchClient.indices().exists(request -> request.index(indexName)).value();
  }

  private static SearchClient searchClient(String indexName) {
    return new SearchClient(openSearchClient, indexName);
  }

  private static String randomIndexName() {
    return "index-" + randomUUID();
  }

  private static IndexDocument getIndexedDocument(UUID identifier) throws IOException {
    var request =
        new GetRequest.Builder()
            .index(SearchClientTest.INDEX_NAME)
            .id(identifier.toString())
            .build();
    return openSearchClient.get(request, IndexDocument.class).source();
  }

  private static ApacheHttpClient5Transport transport(String hostAddress) {
    return ApacheHttpClient5TransportBuilder.builder(HttpHost.create(URI.create(hostAddress)))
        .setMapper(new JacksonJsonpMapper())
        .build();
  }

  private static IndexDocument randomIndexDocument() {
    return IndexDocument.create(randomIndexFraming(), randomApproval(randomHandle()));
  }

  private static IndexFraming randomIndexFraming() {
    return new IndexFraming(
        randomString(),
        Set.of(
            new SourcePerson(
                randomPersonIdentifier().toId(randomString()),
                randomString(),
                randomString(),
                null)),
        Set.of(
            new SourceOrganization(
                randomOrganizationIdentifier().toId(randomString()), randomString())));
  }
}
