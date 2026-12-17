package no.sikt.nva.approvals.index;

import static no.sikt.nva.approvals.index.SourceMappings.CTIS_CLINICAL_TRIAL;
import static no.sikt.nva.approvals.utils.TestUtils.randomApproval;
import static no.sikt.nva.approvals.utils.TestUtils.randomHandle;
import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshotWithContent;
import static nva.commons.core.ioutils.IoUtils.stringFromResources;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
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

  private static Content clinicalTrialContent() {
    return FetchedContent.create(
        JSON_LD_MEDIA_TYPE, stringFromResources(Path.of(CLINICAL_TRIAL_FILE)));
  }
}
