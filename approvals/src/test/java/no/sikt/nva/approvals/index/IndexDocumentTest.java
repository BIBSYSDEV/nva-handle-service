package no.sikt.nva.approvals.index;

import static no.sikt.nva.approvals.utils.TestUtils.randomApproval;
import static no.sikt.nva.approvals.utils.TestUtils.randomHandle;
import static no.sikt.nva.approvals.utils.TestUtils.randomIdentifier;
import static no.sikt.nva.approvals.utils.TestUtils.randomOrganizationIdentifier;
import static no.sikt.nva.approvals.utils.TestUtils.randomPersonIdentifier;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static no.unit.nva.testutils.RandomDataGenerator.randomUri;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import no.sikt.nva.approvals.index.IndexDocument.Display;
import no.sikt.nva.approvals.index.IndexDocument.Identifier;
import no.sikt.nva.approvals.index.IndexFraming.SourceOrganization;
import no.sikt.nva.approvals.index.IndexFraming.SourcePerson;
import no.unit.nva.identifiers.OrganizationIdentifier;
import no.unit.nva.identifiers.PersonIdentifier;
import org.junit.jupiter.api.Test;

class IndexDocumentTest {

  private static final String HOST = randomUri().getHost();
  private static final String CRISTIN = "cristin";
  private static final String PERSON = "person";
  private static final String ORGANIZATION = "organization";

  @Test
  void shouldCreateIndexDocumentWithIdentifierOfApproval() {
    var approval = randomApproval(randomHandle());

    var indexDocument = IndexDocument.create(indexFraming(), approval);

    assertEquals(approval.identifier(), indexDocument.identifier());
  }

  @Test
  void shouldCreateIndexDocumentWithHandleOfApproval() {
    var handle = randomHandle();

    var indexDocument = IndexDocument.create(indexFraming(), randomApproval(handle));

    assertEquals(handle.identifier(), indexDocument.handle());
  }

  @Test
  void shouldCreateIndexDocumentWithNamedIdentifiersOfApproval() {
    var namedIdentifier = randomIdentifier();
    var approval = randomApproval(randomHandle(), namedIdentifier);

    var indexDocument = IndexDocument.create(indexFraming(), approval);

    assertThat(
        indexDocument.identifiers(),
        contains(namedIdentifier.name() + ":" + namedIdentifier.value()));
  }

  @Test
  void shouldCreateIndexDocumentWithTitleOfIndexFraming() {
    var source = indexFraming();

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertEquals(source.title(), indexDocument.title());
  }

  @Test
  void shouldCreateIndexDocumentWithPersonsOfSource() {
    var personIdentifier = randomPersonIdentifier();
    var person = sourcePerson(personIdentifier);
    var source = new IndexFraming(randomString(), Set.of(person), Set.of());

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertThat(
        indexDocument.persons(),
        contains(new IndexDocument.Person(personIdentifier, person.name())));
  }

  @Test
  void shouldCreateIndexDocumentWithOrganizationsOfSource() {
    var organizationIdentifier = randomOrganizationIdentifier();
    var organization = sourceOrganization(organizationIdentifier);
    var source = new IndexFraming(randomString(), Set.of(), Set.of(organization));

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertThat(
        indexDocument.organizations(),
        contains(new IndexDocument.Organization(organizationIdentifier, organization.name())));
  }

  @Test
  void shouldCreateIndexDocumentWithDisplayOfApproval() {
    var handle = randomHandle();
    var namedIdentifier = randomIdentifier();
    var approval = randomApproval(handle, namedIdentifier);
    var source = indexFraming();

    var indexDocument = IndexDocument.create(source, approval);

    var expectedDisplay =
        new Display(
            approval.identifier(),
            handle.identifier(),
            source.title(),
            Set.of(new Identifier(namedIdentifier.name(), namedIdentifier.value())));

    assertEquals(expectedDisplay, indexDocument.display());
  }

  @Test
  void shouldAddApprovalIdentifierToFreeText() {
    var approval = randomApproval(randomHandle());

    var indexDocument = IndexDocument.create(indexFraming(), approval);

    assertThat(indexDocument.freeText(), hasItem(approval.identifier().toString()));
  }

  @Test
  void shouldAddHandleToFreeText() {
    var handle = randomHandle();

    var indexDocument = IndexDocument.create(indexFraming(), randomApproval(handle));

    assertThat(indexDocument.freeText(), hasItem(handle.identifier()));
  }

  @Test
  void shouldAddTitleToFreeText() {
    var source = indexFraming();

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertThat(indexDocument.freeText(), hasItem(source.title()));
  }

  @Test
  void shouldAddPersonNameToFreeText() {
    var source = indexFraming();

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertThat(indexDocument.freeText(), hasItem(source.persons().iterator().next().name()));
  }

  @Test
  void shouldAddPersonIdentifierToFreeText() {
    var personIdentifier = randomPersonIdentifier();
    var source =
        new IndexFraming(
            randomString(),
            Set.of(sourcePerson(personIdentifier)),
            Set.of(sourceOrganization(randomOrganizationIdentifier())));

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertThat(indexDocument.freeText(), hasItem(personIdentifier.value()));
  }

  @Test
  void shouldAddOrganizationNameToFreeText() {
    var source = indexFraming();

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertThat(indexDocument.freeText(), hasItem(source.organizations().iterator().next().name()));
  }

  @Test
  void shouldAddOrganizationIdentifierToFreeText() {
    var organizationIdentifier = randomOrganizationIdentifier();
    var source =
        new IndexFraming(
            randomString(),
            Set.of(sourcePerson(randomPersonIdentifier())),
            Set.of(sourceOrganization(organizationIdentifier)));

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertThat(indexDocument.freeText(), hasItem(organizationIdentifier.value()));
  }

  @Test
  void shouldAddNamedIdentifierValueToFreeText() {
    var namedIdentifier = randomIdentifier();
    var approval = randomApproval(randomHandle(), namedIdentifier);

    var indexDocument = IndexDocument.create(indexFraming(), approval);

    assertThat(indexDocument.freeText(), hasItem(namedIdentifier.value()));
  }

  @Test
  void shouldAddNamedIdentifierNameToFreeText() {
    var namedIdentifier = randomIdentifier();
    var approval = randomApproval(randomHandle(), namedIdentifier);

    var indexDocument = IndexDocument.create(indexFraming(), approval);

    assertThat(indexDocument.freeText(), hasItem(namedIdentifier.name()));
  }

  @Test
  void shouldNotRepeatSameValuesInFreeText() {
    var sharedName = randomString();
    var source =
        new IndexFraming(
            randomString(),
            Set.of(sourcePerson(randomPersonIdentifier())),
            Set.of(
                sourceOrganization(randomOrganizationIdentifier(), sharedName),
                sourceOrganization(randomOrganizationIdentifier(), sharedName)));

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertEquals(1, indexDocument.freeText().stream().filter(sharedName::equals).count());
  }

  @Test
  void shouldNotAddMissingOrganizationIdentifierToFreeText() {
    var source =
        new IndexFraming(
            randomString(),
            Set.of(sourcePerson(randomPersonIdentifier())),
            Set.of(new SourceOrganization(null, randomString())));

    var indexDocument = IndexDocument.create(source, randomApproval(randomHandle()));

    assertThat(indexDocument.freeText(), not(hasItem(nullValue())));
  }

  private static IndexFraming indexFraming() {
    return new IndexFraming(
        randomString(),
        Set.of(sourcePerson(randomPersonIdentifier())),
        Set.of(sourceOrganization(randomOrganizationIdentifier())));
  }

  private static SourcePerson sourcePerson(PersonIdentifier personIdentifier) {
    return new SourcePerson(personIdentifier.toId(HOST), randomString(), randomString());
  }

  private static SourceOrganization sourceOrganization(OrganizationIdentifier organizationIdentifier) {
    return sourceOrganization(organizationIdentifier, randomString());
  }

  private static SourceOrganization sourceOrganization(OrganizationIdentifier organizationIdentifier, String name) {
    return new SourceOrganization(organizationIdentifier.toId(HOST), name);
  }
}
