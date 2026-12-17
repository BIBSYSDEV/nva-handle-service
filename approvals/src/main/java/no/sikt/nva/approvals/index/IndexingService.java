package no.sikt.nva.approvals.index;

import static java.util.Objects.isNull;
import static java.util.Objects.nonNull;
import static java.util.function.Predicate.not;
import static java.util.stream.Collectors.toSet;
import static no.sikt.nva.approvals.index.SourceFramer.isMissingContent;
import static no.sikt.nva.approvals.index.SourceViewGenerator.CURRENT_VIEW_VERSION;
import static nva.commons.core.attempt.Try.attempt;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.BasicSourceView;
import no.sikt.nva.approvals.domain.IdentifierPolicyServiceImpl;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.domain.SourceViewUpdate;
import no.sikt.nva.approvals.domain.StoredSourceView;
import no.sikt.nva.approvals.persistence.ApprovalRepository;
import no.sikt.nva.approvals.persistence.ChangeRepository;
import no.sikt.nva.approvals.persistence.DynamoDbApprovalRepository;
import no.sikt.nva.approvals.persistence.DynamoDbChangeRepository;
import no.sikt.nva.approvals.persistence.DynamoDbSourceViewRepository;
import no.sikt.nva.approvals.persistence.SourceViewRepository;
import nva.commons.core.Environment;
import nva.commons.core.JacocoGenerated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class IndexingService {

  private static final String MISSING_SNAPSHOT_MESSAGE = "Approval is missing snapshot ";
  private static final String APPROVAL_NOT_FOUND_MESSAGE = "Approval not found ";
  private static final String INDEXING_FAILED_MESSAGE =
      "Could not create an index document of approval {}";
  private static final String UNLISTING_FAILED_MESSAGE =
      "Could not delete the indexed document of approval {}";
  private static final String SOURCE_VIEW_FAILED_MESSAGE =
      "Could not update the source view of approval {}";
  private static final String SOURCE_VIEW_REJECTED_MESSAGE =
      "Stored source view of approval {} was not replaced, a newer view is already stored";
  private static final String NO_SOURCE_MAPPING_MESSAGE =
      "No source mapping for approval {}, created a basic source view of snapshot {}";
  private static final Logger LOGGER = LoggerFactory.getLogger(IndexingService.class);

  private final ChangeRepository changeRepository;
  private final ApprovalRepository approvalRepository;
  private final IndexDocumentGenerator generator;
  private final SearchClient searchClient;
  private final SourceViewGenerator sourceViewGenerator;
  private final SourceViewRepository sourceViewRepository;

  public IndexingService(
      ChangeRepository changeRepository,
      ApprovalRepository approvalRepository,
      IndexDocumentGenerator generator,
      SearchClient searchClient,
      SourceViewGenerator sourceViewGenerator,
      SourceViewRepository sourceViewRepository) {
    this.changeRepository = changeRepository;
    this.approvalRepository = approvalRepository;
    this.generator = generator;
    this.searchClient = searchClient;
    this.sourceViewGenerator = sourceViewGenerator;
    this.sourceViewRepository = sourceViewRepository;
  }

  @JacocoGenerated
  public static IndexingService defaultInstance(Environment environment) {
    var approvalRepository = DynamoDbApprovalRepository.defaultInstance(environment);
    var sourceMappingResolver =
        SourceMappingResolver.fromIdentifierPolicies(
            new IdentifierPolicyServiceImpl(approvalRepository));
    return new IndexingService(
        DynamoDbChangeRepository.defaultInstance(environment),
        approvalRepository,
        new IndexDocumentGenerator(sourceMappingResolver),
        SearchClient.defaultInstance(environment),
        new SourceViewGenerator(sourceMappingResolver),
        DynamoDbSourceViewRepository.defaultInstance(environment));
  }

  public IndexingResult index(Collection<UUID> approvalIdentifiers) {
    var withoutContent =
        approvalIdentifiers.stream()
            .map(
                approvalIdentifier ->
                    attempt(() -> changeRepository.findLatestSnapshot(approvalIdentifier))
                        .orElse(failure -> Optional.<SourceSnapshot>empty()))
            .flatMap(Optional::stream)
            .filter(snapshot -> snapshot.fetchedContent().isEmpty())
            .toList();
    var excluded = withoutContent.stream().map(SourceSnapshot::approvalIdentifier).collect(toSet());
    var removed =
        withoutContent.stream()
            .filter(this::markSourceViewRemoved)
            .map(SourceSnapshot::approvalIdentifier)
            .collect(toSet());
    var unlisted = unlistDocuments(removed);
    var indexable = approvalIdentifiers.stream().filter(not(excluded::contains)).toList();
    var indexed = indexDocuments(createIndexDocuments(indexable));
    var handled = handled(approvalIdentifiers, indexed, unlisted);
    return new IndexingResult(handled, failed(approvalIdentifiers, handled));
  }

  private boolean markSourceViewRemoved(SourceSnapshot snapshot) {
    return attempt(() -> removeSourceView(snapshot)).orElse(failure -> skipFailedRemoval(snapshot));
  }

  private boolean removeSourceView(SourceSnapshot snapshot) {
    return sourceViewRepository
        .find(snapshot.approvalIdentifier())
        .filter(stored -> nonNull(stored.view()))
        .map(
            stored ->
                new SourceViewUpdate(
                    snapshot.approvalIdentifier(),
                    snapshot.identifier(),
                    stored.viewVersion(),
                    stored.view()))
        .map(this::markStoredViewRemoved)
        .orElse(true);
  }

  private boolean markStoredViewRemoved(SourceViewUpdate update) {
    var removed = sourceViewRepository.markRemoved(update);
    if (!removed) {
      LOGGER.warn(SOURCE_VIEW_REJECTED_MESSAGE, update.approvalIdentifier());
    }
    return removed;
  }

  private static boolean skipFailedRemoval(SourceSnapshot snapshot) {
    LOGGER.warn(SOURCE_VIEW_FAILED_MESSAGE, snapshot.approvalIdentifier());
    return false;
  }

  private static Set<UUID> handled(
      Collection<UUID> approvalIdentifiers, Set<UUID> indexed, Set<UUID> unlisted) {
    return approvalIdentifiers.stream()
        .filter(identifier -> indexed.contains(identifier) || unlisted.contains(identifier))
        .collect(toSet());
  }

  private List<IndexDocument> createIndexDocuments(Collection<UUID> approvalIdentifiers) {
    return approvalIdentifiers.stream()
        .map(this::generateIndexDocument)
        .flatMap(Optional::stream)
        .toList();
  }

  private static Set<UUID> failed(Collection<UUID> approvalIdentifiers, Set<UUID> indexed) {
    return approvalIdentifiers.stream().filter(not(indexed::contains)).collect(toSet());
  }

  private Set<UUID> unlistDocuments(Set<UUID> approvalIdentifiers) {
    return approvalIdentifiers.isEmpty()
        ? Set.of()
        : attempt(() -> searchClient.delete(approvalIdentifiers))
            .orElse(failure -> skipFailedUnlisting(approvalIdentifiers, failure.getException()));
  }

  private static Set<UUID> skipFailedUnlisting(Set<UUID> approvalIdentifiers, Exception exception) {
    approvalIdentifiers.forEach(
        approvalIdentifier ->
            LOGGER.error(UNLISTING_FAILED_MESSAGE, approvalIdentifier, exception));
    return Set.of();
  }

  private Set<UUID> indexDocuments(Collection<IndexDocument> documents) {
    return documents.isEmpty() ? Set.of() : searchClient.index(documents);
  }

  private Optional<IndexDocument> generateIndexDocument(UUID approvalIdentifier) {
    return attempt(() -> updateSourceViewAndCreateIndexDocument(approvalIdentifier))
        .orElse(failure -> skipApproval(approvalIdentifier, failure.getException()));
  }

  private Optional<IndexDocument> updateSourceViewAndCreateIndexDocument(UUID approvalIdentifier)
      throws IndexingServiceException, IndexDocumentGeneratorException {
    var snapshot = fetchLatestSnapshot(approvalIdentifier);
    var approval = fetchApproval(approvalIdentifier);
    updateSourceView(snapshot, approval);
    return Optional.of(generator.generate(snapshot, approval));
  }

  private void updateSourceView(SourceSnapshot snapshot, Approval approval) {
    if (isSourceViewOutdated(snapshot, approval)) {
      createSourceViewUpdate(snapshot, approval).ifPresent(this::saveSourceView);
    }
  }

  private void saveSourceView(SourceViewUpdate update) {
    if (!sourceViewRepository.save(update)) {
      LOGGER.warn(SOURCE_VIEW_REJECTED_MESSAGE, update.approvalIdentifier());
    } else if (update.view() instanceof BasicSourceView) {
      LOGGER.warn(
          NO_SOURCE_MAPPING_MESSAGE, update.approvalIdentifier(), update.snapshotIdentifier());
    }
  }

  private boolean isSourceViewOutdated(SourceSnapshot snapshot, Approval approval) {
    return sourceViewRepository
        .find(snapshot.approvalIdentifier())
        .map(stored -> isOutdated(stored, snapshot, approval))
        .orElse(true);
  }

  private boolean isOutdated(StoredSourceView stored, SourceSnapshot snapshot, Approval approval) {
    return isFromOlderSnapshot(stored, snapshot)
        || isOutdatedViewOfSameSnapshot(stored, snapshot, approval);
  }

  private static boolean isFromOlderSnapshot(StoredSourceView stored, SourceSnapshot snapshot) {
    return stored.snapshotIdentifier().compareTo(snapshot.identifier()) < 0;
  }

  private boolean isOutdatedViewOfSameSnapshot(
      StoredSourceView stored, SourceSnapshot snapshot, Approval approval) {
    return stored.snapshotIdentifier().equals(snapshot.identifier())
        && (isOutdatedView(stored) || isFallbackViewOfMappedSource(stored, snapshot, approval));
  }

  private boolean isFallbackViewOfMappedSource(
      StoredSourceView stored, SourceSnapshot snapshot, Approval approval) {
    return stored.view() instanceof BasicSourceView
        && stored.viewVersion() <= CURRENT_VIEW_VERSION
        && !isMissingContent(snapshot)
        && sourceViewGenerator.hasMapping(snapshot, approval.customerIdentifier());
  }

  private static boolean isOutdatedView(StoredSourceView stored) {
    return stored.viewVersion() < CURRENT_VIEW_VERSION || isUnreadableCurrentView(stored);
  }

  private static boolean isUnreadableCurrentView(StoredSourceView stored) {
    return stored.viewVersion() == CURRENT_VIEW_VERSION && isNull(stored.view());
  }

  private Optional<SourceViewUpdate> createSourceViewUpdate(
      SourceSnapshot snapshot, Approval approval) {
    try {
      return Optional.of(
          new SourceViewUpdate(
              snapshot.approvalIdentifier(),
              snapshot.identifier(),
              CURRENT_VIEW_VERSION,
              sourceViewGenerator.generate(snapshot, approval.customerIdentifier())));
    } catch (SourceViewGeneratorException exception) {
      LOGGER.error(SOURCE_VIEW_FAILED_MESSAGE, snapshot.approvalIdentifier(), exception);
      return Optional.empty();
    }
  }

  private static Optional<IndexDocument> skipApproval(
      UUID approvalIdentifier, Exception exception) {
    LOGGER.error(INDEXING_FAILED_MESSAGE, approvalIdentifier, exception);
    return Optional.empty();
  }

  private SourceSnapshot fetchLatestSnapshot(UUID approvalIdentifier)
      throws IndexingServiceException {
    return changeRepository
        .findLatestSnapshot(approvalIdentifier)
        .orElseThrow(
            () -> new IndexingServiceException(MISSING_SNAPSHOT_MESSAGE + approvalIdentifier));
  }

  private Approval fetchApproval(UUID approvalIdentifier) throws IndexingServiceException {
    return approvalRepository
        .findByApprovalIdentifier(approvalIdentifier)
        .orElseThrow(
            () -> new IndexingServiceException(APPROVAL_NOT_FOUND_MESSAGE + approvalIdentifier));
  }
}
