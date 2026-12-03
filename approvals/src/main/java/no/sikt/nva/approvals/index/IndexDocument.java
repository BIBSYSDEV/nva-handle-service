package no.sikt.nva.approvals.index;

import com.fasterxml.jackson.annotation.JsonTypeName;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.index.IndexFraming.SourceOrganization;
import no.sikt.nva.approvals.index.IndexFraming.SourcePerson;
import no.unit.nva.identifiers.OrganizationIdentifier;
import no.unit.nva.identifiers.PersonIdentifier;
import no.unit.nva.identifiers.UriIdentifier;

public record IndexDocument(
    UUID identifier,
    String handle,
    String title,
    Set<Person> persons,
    Set<Organization> organizations,
    Set<String> identifiers,
    Display display,
    Set<String> freeText) {

  private static final String APPROVAL = "Approval";

  public static IndexDocument create(IndexFraming source, Approval approval) {
    var identifier = approval.identifier();
    var identifiers = getIdentifiers(approval);
    var handle = approval.handle().identifier();
    var display = new Display(approval.identifier(), handle, source.title(), identifiers);
    var searchableIdentifiers = getSearchableIdentifiers(identifiers);
    var persons = getPersons(source);
    var organizations = getOrganizations(source);
    return new IndexDocument(
        identifier,
        handle,
        source.title(),
        persons,
        organizations,
        searchableIdentifiers,
        display,
        getFreeText(identifier, handle, source.title(), persons, organizations, identifiers));
  }

  private static Set<String> getFreeText(
      UUID identifier,
      String handle,
      String title,
      Set<Person> persons,
      Set<Organization> organizations,
      Set<Identifier> identifiers) {
    return Stream.of(
            Stream.of(identifier.toString(), handle, title),
            persons.stream()
                .flatMap(person -> Stream.of(getIdentifier(person.id()), person.name())),
            organizations.stream()
                .flatMap(
                    organization ->
                        Stream.of(getIdentifier(organization.id()), organization.name())),
            identifiers.stream()
                .flatMap(
                    namedIdentifier -> Stream.of(namedIdentifier.name(), namedIdentifier.value())))
        .flatMap(Function.identity())
        .filter(Objects::nonNull)
        .collect(Collectors.toSet());
  }

  private static String getIdentifier(UriIdentifier<?> identifier) {
    return Optional.ofNullable(identifier)
        .map(UriIdentifier::value)
        .map(Object::toString)
        .orElse(null);
  }

  private static Set<String> getSearchableIdentifiers(Set<Identifier> identifiers) {
    return identifiers.stream()
        .map(identifier -> IdentifierFilter.namespaced(identifier.name(), identifier.value()))
        .collect(Collectors.toSet());
  }

  private static Set<Identifier> getIdentifiers(Approval approval) {
    return approval.namedIdentifiers().stream()
        .map(identifier -> new Identifier(identifier.name(), identifier.value()))
        .collect(Collectors.toSet());
  }

  private static Set<Organization> getOrganizations(IndexFraming source) {
    return source.organizations().stream()
        .map(IndexDocument::toOrganization)
        .collect(Collectors.toSet());
  }

  private static Organization toOrganization(SourceOrganization organization) {
    return Optional.ofNullable(organization.id())
        .map(OrganizationIdentifier::fromUri)
        .map(id -> new Organization(id, organization.name()))
        .orElse(new Organization(null, organization.name()));
  }

  private static Set<Person> getPersons(IndexFraming source) {
    return source.persons().stream().map(IndexDocument::toPerson).collect(Collectors.toSet());
  }

  private static Person toPerson(SourcePerson person) {
    return Optional.ofNullable(person.id())
        .map(PersonIdentifier::fromUri)
        .map(id -> new Person(id, person.name()))
        .orElse(new Person(null, person.name()));
  }

  record Person(PersonIdentifier id, String name) {}

  record Organization(OrganizationIdentifier id, String name) {}

  public record Identifier(String name, String value) {}

  @JsonTypeName(APPROVAL)
  public record Display(UUID id, String handle, String title, Set<Identifier> identifiers) {}
}
