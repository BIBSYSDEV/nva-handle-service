package no.sikt.nva.approvals.utils;

import static java.time.temporal.ChronoUnit.MILLIS;
import static java.util.UUID.randomUUID;
import static no.sikt.nva.approvals.domain.ApprovalActivity.CREATE_APPROVAL;
import static no.unit.nva.testutils.RandomDataGenerator.randomInteger;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static no.unit.nva.testutils.RandomDataGenerator.randomUri;

import java.net.URI;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import no.sikt.nva.approvals.domain.Agent;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.ApprovalActivity;
import no.sikt.nva.approvals.domain.ApprovalRevision;
import no.sikt.nva.approvals.domain.ApprovalRevisionTrigger;
import no.sikt.nva.approvals.domain.Content;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.Handle;
import no.sikt.nva.approvals.domain.IdentifierPolicy;
import no.sikt.nva.approvals.domain.NamedIdentifier;
import no.sikt.nva.approvals.domain.OAuth2ClientCredentials;
import no.sikt.nva.approvals.domain.SourceChangedEventTrigger;
import no.sikt.nva.approvals.domain.SourceConfig;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.persistence.ApprovalDao;
import no.sikt.nva.approvals.persistence.HandleDao;
import no.sikt.nva.approvals.persistence.NamedIdentifierQueryObject;
import no.sikt.nva.approvals.snapshot.CreateSnapshotRequest;
import no.unit.nva.identifiers.CustomerIdentifier;
import no.unit.nva.identifiers.OrganizationIdentifier;
import no.unit.nva.identifiers.PersonIdentifier;
import no.unit.nva.identifiers.SortableIdentifier;
import nva.commons.core.paths.UriWrapper;

public class TestUtils {

  private static final Random RANDOM = new Random();
  private static final int MAX_TIMESTAMP_AGE_IN_SECONDS = 100_000;

  public static Approval randomApproval(UUID identifier, URI source) {
    return randomApproval(identifier, randomIdentifiers(), source, randomHandle());
  }

  public static Approval randomApproval(
      Collection<NamedIdentifier> namedIdentifiers, UUID identifier) {
    return randomApproval(identifier, namedIdentifiers, randomUri(), randomHandle());
  }

  public static Approval randomApproval(Handle handle) {
    return randomApproval(randomUUID(), randomIdentifiers(), randomUri(), handle);
  }

  public static Approval randomApproval(Handle handle, NamedIdentifier namedIdentifier) {
    return randomApproval(randomUUID(), List.of(namedIdentifier), randomUri(), handle);
  }

  public static Approval randomApproval(NamedIdentifier namedIdentifier) {
    return randomApproval(randomUUID(), List.of(namedIdentifier), randomUri(), randomHandle());
  }

  public static Approval randomApproval(
      UUID identifier, Collection<NamedIdentifier> namedIdentifiers, URI source, Handle handle) {
    return randomApproval(identifier, namedIdentifiers, source, handle, randomCustomerIdentifier());
  }

  public static Approval randomApproval(
      UUID identifier,
      Collection<NamedIdentifier> namedIdentifiers,
      URI source,
      Handle handle,
      CustomerIdentifier customerIdentifier) {
    return new Approval(identifier, namedIdentifiers, source, handle, customerIdentifier);
  }

  public static Approval randomApproval(
      URI source, Handle handle, CustomerIdentifier customerIdentifier) {
    return new Approval(randomUUID(), randomIdentifiers(), source, handle, customerIdentifier);
  }

  public static ApprovalRevision randomRevision(Approval approval, ApprovalActivity activity) {
    return ApprovalRevision.create(
        approval,
        randomAgent(approval.customerIdentifier()),
        activity,
        randomUri(),
        randomUri(),
        Instant.now());
  }

  public static Agent randomAgent() {
    return randomAgent(randomCustomerIdentifier());
  }

  public static Agent randomAgent(CustomerIdentifier customerIdentifier) {
    return new Agent(customerIdentifier, randomString());
  }

  public static Instant randomTimestamp() {
    return Instant.now()
        .minusSeconds(RANDOM.nextInt(MAX_TIMESTAMP_AGE_IN_SECONDS))
        .truncatedTo(MILLIS);
  }

  public static List<NamedIdentifier> randomIdentifiers() {
    return List.of(randomIdentifier());
  }

  public static List<NamedIdentifier> randomIdentifiers(int count) {
    return IntStream.range(0, count).mapToObj(_ -> randomIdentifier()).toList();
  }

  public static NamedIdentifier randomIdentifier() {
    return new NamedIdentifier(randomString(), randomString());
  }

  public static NamedIdentifierQueryObject randomIdentifierQueryObject() {
    return new NamedIdentifierQueryObject(
        randomString(),
        randomString(),
        ApprovalDao.toDatabaseIdentifier(randomUUID()),
        HandleDao.toDatabaseIdentifier(randomHandle()));
  }

  public static CustomerIdentifier randomCustomerIdentifier() {
    return CustomerIdentifier.fromValue(randomUUID().toString());
  }

  public static PersonIdentifier randomPersonIdentifier() {
    return PersonIdentifier.fromValue(randomInteger().toString());
  }

  public static OrganizationIdentifier randomOrganizationIdentifier() {
    return OrganizationIdentifier.fromValue(
        "%d.%d.%d.%d"
            .formatted(randomInteger(), randomInteger(), randomInteger(), randomInteger()));
  }

  public static NamedIdentifierQueryObject toIdentifierQueryObject(NamedIdentifier identifier) {
    return new NamedIdentifierQueryObject(
        identifier.name(),
        identifier.value(),
        ApprovalDao.toDatabaseIdentifier(randomUUID()),
        HandleDao.toDatabaseIdentifier(randomHandle()));
  }

  public static CreateSnapshotRequest randomSourceChange() {
    return randomSourceChange(randomUUID(), randomString());
  }

  public static CreateSnapshotRequest randomSourceChange(
      UUID approvalIdentifier, String cloudEventIdentifier) {
    return randomSourceChange(approvalIdentifier, cloudEventIdentifier, Instant.now());
  }

  public static CreateSnapshotRequest randomSourceChange(
      UUID approvalIdentifier, String cloudEventIdentifier, Instant timestamp) {
    return new CreateSnapshotRequest(
        approvalIdentifier,
        randomAgent(),
        randomUri(),
        new SourceChangedEventTrigger(
            SortableIdentifier.create(timestamp, randomUUID()), cloudEventIdentifier),
        timestamp);
  }

  public static CreateSnapshotRequest randomRevisionChange(
      UUID approvalIdentifier, Instant timestamp) {
    return randomRevisionChange(approvalIdentifier, timestamp, CREATE_APPROVAL);
  }

  public static CreateSnapshotRequest randomRevisionChange(
      UUID approvalIdentifier, Instant timestamp, ApprovalActivity activity) {
    return new CreateSnapshotRequest(
        approvalIdentifier,
        randomAgent(),
        randomUri(),
        new ApprovalRevisionTrigger(SortableIdentifier.create(timestamp, randomUUID()), activity),
        timestamp);
  }

  public static SourceSnapshot randomSourceSnapshot() {
    return randomSourceSnapshot(randomUUID());
  }

  public static SourceSnapshot randomSourceSnapshot(UUID approvalIdentifier) {
    return SourceSnapshot.create(
        randomSourceChange(approvalIdentifier, randomString()), randomContent(), randomTimestamp());
  }

  public static SourceSnapshot randomSourceSnapshotWithContent(Content content) {
    return SourceSnapshot.create(
        randomSourceChange(randomUUID(), randomString()), content, randomTimestamp());
  }

  public static SourceSnapshot randomSourceSnapshot(UUID approvalIdentifier, Instant timestamp) {
    return SourceSnapshot.create(
        randomSourceChange(approvalIdentifier, randomString(), timestamp),
        randomContent(),
        timestamp);
  }

  public static Content randomContent() {
    return FetchedContent.create(randomString(), randomString());
  }

  public static Handle randomHandle() {
    return new Handle(
        UriWrapper.fromUri("https://hdl.handle.net")
            .addChild(randomString())
            .addChild(randomString())
            .getUri());
  }

  public static SourceConfig randomSourceConfig() {
    return new SourceConfig(randomUri(), new OAuth2ClientCredentials(randomString()));
  }

  public static IdentifierPolicy randomIdentifierPolicy() {
    return new IdentifierPolicy(Set.of(randomString()));
  }
}
