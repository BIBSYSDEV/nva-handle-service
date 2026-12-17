package no.sikt.nva.approvals.index;

import static no.sikt.nva.approvals.index.SourceMappings.CTIS_CLINICAL_TRIAL;
import static no.sikt.nva.approvals.index.SourceMappings.REK_APPROVAL;
import static no.sikt.nva.approvals.utils.TestUtils.randomApproval;
import static no.sikt.nva.approvals.utils.TestUtils.randomHandle;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshotWithContent;
import static nva.commons.core.ioutils.IoUtils.stringFromResources;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.Optional;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.Content;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.unit.nva.identifiers.OrganizationIdentifier;
import no.unit.nva.identifiers.PersonIdentifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IndexDocumentGeneratorTest {

  private static final String JSON_LD_MEDIA_TYPE = "application/ld+json";
  private static final String CLINICAL_TRIAL_FILE = "clinical-trial.json";
  private static final String REK_FILE = "rek-approval.json";
  private static final String OLA_ID = "https://api.test.nva.aws.unit.no/cristin/person/23297";
  private static final String UIO_ID =
      "https://api.test.nva.aws.unit.no/cristin/organization/185.0.0.0";
  private static final String REK_ORGANIZATION_ID =
      "https://utvikling.rek.insights.no/rest/public/endpoints/nva/organization/185";
  private static final String REK_APPROVAL_WITH_TITLE_ONLY =
      """
      {"@context": "https://utvikling.rek.insights.no/rest/public/endpoints/nva-context/v1",
       "type": "RekApproval",
       "project": {"type": "ResearchProject", "title": {"nb": "Uten personer"}}}\
      """;
  private static final String KARI_WITH_ALL_NAMES =
      """
      "fullName": "Kari Nordmann",
                "givenName": "Kari",
                "familyName": "Nordmann"\
      """;
  private static final String CLINICAL_TRIAL_TITLE = "METIMMOX-2: Test Clinical Trial";
  private static final String FIRST_INVESTIGATOR_ID = "23297";
  private static final String SECOND_INVESTIGATOR_ID = "23298";
  private static final String FIRST_TRIAL_SITE_ID = "1972.0.0.0";
  private static final String SECOND_TRIAL_SITE_ID = "1104.0.0.0";

  private static final IndexDocumentGenerator UNMAPPED_GENERATOR =
      new IndexDocumentGenerator((customer, source) -> Optional.empty());

  private IndexDocumentGenerator generator;
  private Approval approval;

  @BeforeEach
  void setUp() {
    generator =
        new IndexDocumentGenerator((customer, source) -> SourceMappings.named(CTIS_CLINICAL_TRIAL));
    approval = randomApproval(randomHandle());
  }

  @Test
  void shouldGenerateIndexDocumentWithApprovalIdentifier() throws IndexDocumentGeneratorException {
    var snapshot = randomSourceSnapshotWithContent(clinicalTrialContent());

    var indexDocument = generator.generate(snapshot, approval);

    assertEquals(approval.identifier(), indexDocument.identifier());
  }

  @Test
  void shouldGenerateIndexDocumentWithClinicalTrialTitle() throws IndexDocumentGeneratorException {
    var snapshot = randomSourceSnapshotWithContent(clinicalTrialContent());

    var indexDocument = generator.generate(snapshot, approval);

    assertEquals(CLINICAL_TRIAL_TITLE, indexDocument.title());
  }

  @Test
  void shouldGenerateIndexDocumentWithInvestigatorsAsPersons()
      throws IndexDocumentGeneratorException {
    var snapshot = randomSourceSnapshotWithContent(clinicalTrialContent());

    var indexDocument = generator.generate(snapshot, approval);

    assertThat(
        indexDocument.persons().stream()
            .map(IndexDocument.Person::id)
            .map(PersonIdentifier::value)
            .toList(),
        hasItems(FIRST_INVESTIGATOR_ID, SECOND_INVESTIGATOR_ID));
  }

  @Test
  void shouldGenerateIndexDocumentWithCristinIdAndDepartmentOfTrialSitesAsOrganizations()
      throws IndexDocumentGeneratorException {
    var snapshot = randomSourceSnapshotWithContent(clinicalTrialContent());

    var indexDocument = generator.generate(snapshot, approval);

    assertThat(
        indexDocument.organizations(),
        containsInAnyOrder(
            new IndexDocument.Organization(
                OrganizationIdentifier.fromValue(FIRST_TRIAL_SITE_ID),
                "Akershus University Hospital"),
            new IndexDocument.Organization(
                OrganizationIdentifier.fromValue(SECOND_TRIAL_SITE_ID),
                "Oslo University Hospital")));
  }

  @Test
  void shouldThrowIndexDocumentGeneratorExceptionWhenProvidedSnapshotIsNull() {
    var emptyContent = new FetchedContent(null, null, null);
    var snapshot = randomSourceSnapshotWithContent(emptyContent);

    assertThrows(
        IndexDocumentGeneratorException.class, () -> generator.generate(snapshot, approval));
  }

  @ParameterizedTest
  @ValueSource(strings = {"not json", "[]", "\"text\""})
  void shouldThrowIndexDocumentGeneratorExceptionWhenContentIsNotJsonObject(String body) {
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    assertThrows(
        IndexDocumentGeneratorException.class, () -> generator.generate(snapshot, approval));
  }

  @Test
  void shouldIndexApprovalDataWhenSourceHasNoMapping() throws IndexDocumentGeneratorException {
    var body =
        """
        {"@context": "https://example.org/context.json", "title": "Unmapped"}\
        """;
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    var indexDocument = UNMAPPED_GENERATOR.generate(snapshot, approval);

    assertEquals(approval.identifier(), indexDocument.identifier());
    assertEquals(approval.handle().identifier(), indexDocument.handle());
  }

  @Test
  void shouldIndexFallbackTitleWhenSourceHasNoMapping() throws IndexDocumentGeneratorException {
    var body =
        """
        {"@context": "https://example.org/context.json", "publicTitle": "Unmapped title"}\
        """;
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    var indexDocument = UNMAPPED_GENERATOR.generate(snapshot, approval);

    assertEquals("Unmapped title", indexDocument.title());
  }

  @Test
  void shouldThrowIndexDocumentGeneratorExceptionWhenFramingOfMappedSourceFindsNothing() {
    var body =
        """
        {"@context": "https://api.legemiddelverket.no/ctis/context/clinical-trial.json",
         "type": "Biobank"}\
        """;
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    var exception =
        assertThrows(
            IndexDocumentGeneratorException.class, () -> generator.generate(snapshot, approval));

    assertThat(exception.getCause().getMessage(), containsString("Framing found nothing to index"));
  }

  @Test
  void shouldIndexTitlePersonsInstitutionsAndAffiliationsOfRekApproval()
      throws IndexDocumentGeneratorException {
    var rekGenerator =
        new IndexDocumentGenerator((customer, source) -> SourceMappings.named(REK_APPROVAL));
    var content = FetchedContent.create(JSON_LD_MEDIA_TYPE, stringFromResources(Path.of(REK_FILE)));

    var indexDocument = rekGenerator.generate(randomSourceSnapshotWithContent(content), approval);

    assertEquals("Test av behandling i et testprosjekt", indexDocument.title());
    assertThat(
        indexDocument.persons(),
        containsInAnyOrder(
            new IndexDocument.Person(
                PersonIdentifier.fromValue(FIRST_INVESTIGATOR_ID), "Ola Nordmann"),
            new IndexDocument.Person(null, "Kari Nordmann")));
    assertThat(
        indexDocument.organizations(),
        containsInAnyOrder(
            organization("184.0.0.0", "Universitetet i Bergen"),
            organization("185.0.0.0", "Universitetet i Oslo"),
            organization("186.0.0.0", "UiT Norges arktiske universitet")));
  }

  @Test
  void shouldIndexRekApprovalWhenTheSameAgentIsNamedDifferentlyOrOnlyInEnglish()
      throws IndexDocumentGeneratorException {
    var rekGenerator =
        new IndexDocumentGenerator((customer, source) -> SourceMappings.named(REK_APPROVAL));
    var body =
        stringFromResources(Path.of(REK_FILE))
            .replace("\"givenName\": \"Ola\"", "\"givenName\": \"Ola Normann\"")
            .replace("\"fullName\": \"Kari Nordmann\",", "\"id\": \"%s\",".formatted(OLA_ID))
            .replace("{ \"nb\": \"Universitetet i Oslo\" }", "{ \"en\": \"University of Oslo\" }");
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    var indexDocument = rekGenerator.generate(snapshot, approval);

    assertThat(
        indexDocument.persons().stream().map(IndexDocument.Person::id).toList(),
        contains(PersonIdentifier.fromValue(FIRST_INVESTIGATOR_ID)));
    assertThat(
        indexDocument.organizations(), hasItems(organization("185.0.0.0", "University of Oslo")));
  }

  @Test
  void shouldIndexRekOrganizationWithoutNameAndPersonsWithoutGivenName()
      throws IndexDocumentGeneratorException {
    var rekGenerator =
        new IndexDocumentGenerator((customer, source) -> SourceMappings.named(REK_APPROVAL));
    var body =
        stringFromResources(Path.of(REK_FILE))
            .replace("{ \"nb\": \"Universitetet i Oslo\" }", "null")
            .replace("\"givenName\": \"Ola\",", "")
            .replace("\"givenName\": \"Kari\",", "");
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    var indexDocument = rekGenerator.generate(snapshot, approval);

    assertThat(indexDocument.organizations(), hasItems(organization("185.0.0.0", null)));
    assertThat(
        indexDocument.persons(),
        containsInAnyOrder(
            new IndexDocument.Person(PersonIdentifier.fromValue(FIRST_INVESTIGATOR_ID), "Nordmann"),
            new IndexDocument.Person(null, "Kari Nordmann")));
  }

  @Test
  void shouldIndexRekOrganizationByNameOnlyWhenIdIsNotCristinUri()
      throws IndexDocumentGeneratorException {
    var rekGenerator =
        new IndexDocumentGenerator((customer, source) -> SourceMappings.named(REK_APPROVAL));
    var body = stringFromResources(Path.of(REK_FILE)).replace(UIO_ID, REK_ORGANIZATION_ID);
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    var indexDocument = rekGenerator.generate(snapshot, approval);

    assertThat(
        indexDocument.organizations(),
        hasItems(new IndexDocument.Organization(null, "Universitetet i Oslo")));
  }

  @Test
  void shouldIndexRekPersonByFullNameWhenGivenAndFamilyNameAreMissing()
      throws IndexDocumentGeneratorException {
    var rekGenerator =
        new IndexDocumentGenerator((customer, source) -> SourceMappings.named(REK_APPROVAL));
    var body =
        stringFromResources(Path.of(REK_FILE))
            .replace(KARI_WITH_ALL_NAMES, "\"fullName\": \"Kari Hansen\"");
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    var indexDocument = rekGenerator.generate(snapshot, approval);

    assertThat(indexDocument.persons(), hasItems(new IndexDocument.Person(null, "Kari Hansen")));
  }

  @Test
  void shouldNotIndexRekProjectManagerRoleAsOrganizationWhenRoleHasId()
      throws IndexDocumentGeneratorException {
    var rekGenerator =
        new IndexDocumentGenerator((customer, source) -> SourceMappings.named(REK_APPROVAL));
    var body =
        stringFromResources(Path.of(REK_FILE))
            .replace(
                "\"type\": \"ProjectManager\",",
                "\"type\": \"ProjectManager\", \"id\": \"https://example.org/role/1\",");
    var snapshot = randomSourceSnapshotWithContent(FetchedContent.create(JSON_LD_MEDIA_TYPE, body));

    var indexDocument = rekGenerator.generate(snapshot, approval);

    assertThat(
        indexDocument.organizations(), not(hasItem(new IndexDocument.Organization(null, null))));
  }

  @Test
  void shouldIndexRekApprovalWithoutPersonsAndOrganizations()
      throws IndexDocumentGeneratorException {
    var rekGenerator =
        new IndexDocumentGenerator((customer, source) -> SourceMappings.named(REK_APPROVAL));
    var content = FetchedContent.create(JSON_LD_MEDIA_TYPE, REK_APPROVAL_WITH_TITLE_ONLY);

    var indexDocument = rekGenerator.generate(randomSourceSnapshotWithContent(content), approval);

    assertEquals("Uten personer", indexDocument.title());
    assertThat(indexDocument.persons(), empty());
    assertThat(indexDocument.organizations(), empty());
  }

  private static IndexDocument.Organization organization(String identifier, String name) {
    return new IndexDocument.Organization(OrganizationIdentifier.fromValue(identifier), name);
  }

  private static Content clinicalTrialContent() {
    return FetchedContent.create(
        JSON_LD_MEDIA_TYPE, stringFromResources(Path.of(CLINICAL_TRIAL_FILE)));
  }
}
