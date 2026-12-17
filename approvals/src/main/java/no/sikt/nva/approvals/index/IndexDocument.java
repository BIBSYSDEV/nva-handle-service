package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.annotation.JsonTypeName;
import java.net.URI;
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
    return new Organization(
        cristinIdentifier(organization.id(), OrganizationIdentifier::fromUri), organization.name());
  }

  private static Set<Person> getPersons(IndexFraming source) {
    return source.persons().stream().map(IndexDocument::toPerson).collect(Collectors.toSet());
  }

  private static Person toPerson(SourcePerson person) {
    return new Person(cristinIdentifier(person.id(), PersonIdentifier::fromUri), person.name());
  }

  private static <T> T cristinIdentifier(URI id, Function<URI, T> toIdentifier) {
    return Optional.ofNullable(id)
        .flatMap(uri -> attempt(() -> toIdentifier.apply(uri)).toOptional())
        .orElse(null);
  }

  record Person(PersonIdentifier id, String name) {}

  record Organization(OrganizationIdentifier id, String name) {}

  public record Identifier(String name, String value) {}

  @JsonTypeName(APPROVAL)
  public record Display(UUID id, String handle, String title, Set<Identifier> identifiers) {}
}
