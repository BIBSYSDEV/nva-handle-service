package no.sikt.nva.approvals.domain;

import static no.sikt.nva.approvals.utils.ValidationUtils.shouldNotBeEmpty;

import java.net.URI;
import java.util.Collection;
import java.util.Objects;
import java.util.UUID;
import no.unit.nva.identifiers.CustomerIdentifier;
import no.unit.nva.identifiers.SortableIdentifier;

public record Approval(
    UUID identifier,
    Collection<NamedIdentifier> namedIdentifiers,
    URI source,
    Handle handle,
    CustomerIdentifier customerIdentifier,
    SortableIdentifier version) {

  public Approval(
      UUID identifier,
      Collection<NamedIdentifier> namedIdentifiers,
      URI source,
      Handle handle,
      CustomerIdentifier customerIdentifier) {
    this(identifier, namedIdentifiers, source, handle, customerIdentifier, null);
  }

  public Approval {
    Objects.requireNonNull(source, "Source is mandatory for approval creation");
    Objects.requireNonNull(identifier, "Identifier is mandatory for approval creation");
    Objects.requireNonNull(handle, "Handle is mandatory for approval creation");
    Objects.requireNonNull(namedIdentifiers, "List is mandatory for approval creation");
    shouldNotBeEmpty(namedIdentifiers, "Identifiers are mandatory for approval creation");
  }

  Approval withVersion(SortableIdentifier newVersion) {
    return new Approval(
        identifier, namedIdentifiers, source, handle, customerIdentifier, newVersion);
  }

  public void ensureOwnedBy(CustomerIdentifier customerIdentifier)
      throws CustomerMismatchException {
    if (!customerIdentifier.equals(this.customerIdentifier)) {
      throw new CustomerMismatchException();
    }
  }

  public void ensureSourceIs(URI source) throws SourceMismatchException {
    if (!source.equals(this.source)) {
      throw new SourceMismatchException();
    }
  }
}
