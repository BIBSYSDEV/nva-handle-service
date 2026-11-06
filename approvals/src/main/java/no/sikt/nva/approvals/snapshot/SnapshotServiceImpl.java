package no.sikt.nva.approvals.snapshot;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import no.sikt.nva.approvals.domain.ApprovalModifiedException;
import no.sikt.nva.approvals.domain.Content;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.NotFoundContent;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.persistence.ChangeRepository;
import no.sikt.nva.approvals.persistence.DynamoDbChangeRepository;
import no.sikt.nva.approvals.persistence.DynamoDbLatestSnapshotRepository;
import no.sikt.nva.approvals.persistence.LatestSnapshotRepository;
import no.sikt.nva.approvals.persistence.SnapshotState;
import no.sikt.nva.approvals.source.SourceClient;
import no.sikt.nva.approvals.source.SourceClientException;
import no.sikt.nva.approvals.source.SourceResponse;
import nva.commons.core.Environment;
import nva.commons.core.JacocoGenerated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SnapshotServiceImpl implements SnapshotService {

  private static final Logger LOGGER = LoggerFactory.getLogger(SnapshotServiceImpl.class);
  private static final String SOURCE_NOT_FOUND_MESSAGE =
      "Source of approval {} was not found, storing a snapshot without content";
  private static final String SKIPPED_MESSAGE =
      "Skipped snapshot of approval {}: approval not found or source is no longer {}";
  private static final int FIRST_ATTEMPT = 1;
  private static final int MAX_ATTEMPTS = 3;

  private final LatestSnapshotRepository latestSnapshotRepository;
  private final ChangeRepository changeRepository;
  private final SourceClient sourceClient;

  public SnapshotServiceImpl(
      LatestSnapshotRepository latestSnapshotRepository,
      ChangeRepository changeRepository,
      SourceClient sourceClient) {
    this.latestSnapshotRepository = latestSnapshotRepository;
    this.changeRepository = changeRepository;
    this.sourceClient = sourceClient;
  }

  @JacocoGenerated
  public static SnapshotService defaultInstance(Environment environment) {
    return new SnapshotServiceImpl(
        DynamoDbLatestSnapshotRepository.defaultInstance(environment),
        DynamoDbChangeRepository.defaultInstance(environment),
        SourceClient.defaultInstance(environment));
  }

  @Override
  public void createSnapshot(CreateSnapshotRequest createSnapshotRequest)
      throws SourceClientException {
    for (var attempt = FIRST_ATTEMPT; attempt <= MAX_ATTEMPTS; attempt++) {
      var state = findStateOfCurrentSource(createSnapshotRequest);
      if (state.isEmpty()) {
        LOGGER.info(
            SKIPPED_MESSAGE,
            createSnapshotRequest.approvalIdentifier(),
            createSnapshotRequest.source());
        return;
      }
      var content = fetchContent(createSnapshotRequest);
      try {
        saveIfChanged(createSnapshotRequest, content, state.get());
        return;
      } catch (ApprovalModifiedException exception) {
        if (attempt == MAX_ATTEMPTS) {
          throw exception;
        }
      }
    }
  }

  private void saveIfChanged(
      CreateSnapshotRequest createSnapshotRequest, Content content, SnapshotState state) {
    if (hasChangedSinceLatestSnapshot(createSnapshotRequest, content)) {
      latestSnapshotRepository.saveAsLatestSnapshot(
          SourceSnapshot.create(createSnapshotRequest, content, Instant.now()), state);
    }
  }

  private Optional<SnapshotState> findStateOfCurrentSource(
      CreateSnapshotRequest createSnapshotRequest) {
    return latestSnapshotRepository
        .findSnapshotStateConsistently(createSnapshotRequest.approvalIdentifier())
        .filter(state -> createSnapshotRequest.source().equals(state.source()));
  }

  private boolean hasChangedSinceLatestSnapshot(
      CreateSnapshotRequest createSnapshotRequest, Content content) {
    return changeRepository
        .findLatestSnapshot(createSnapshotRequest.approvalIdentifier())
        .map(latestSnapshot -> hasChanged(latestSnapshot, createSnapshotRequest, content))
        .orElse(true);
  }

  private static boolean hasChanged(
      SourceSnapshot latestSnapshot, CreateSnapshotRequest createSnapshotRequest, Content content) {
    return !latestSnapshot.source().equals(createSnapshotRequest.source())
        || !isSameContent(latestSnapshot.content(), content);
  }

  private static boolean isSameContent(Content storedContent, Content fetchedContent) {
    return switch (storedContent) {
      case NotFoundContent _ -> fetchedContent instanceof NotFoundContent;
      case FetchedContent stored ->
          fetchedContent instanceof FetchedContent fetched
              && Objects.equals(stored.hash(), fetched.hash());
    };
  }

  private Content fetchContent(CreateSnapshotRequest createSnapshotRequest)
      throws SourceClientException {
    return sourceClient
        .fetchSource(
            createSnapshotRequest.source(), createSnapshotRequest.agent().customerIdentifier())
        .map(SnapshotServiceImpl::toContent)
        .orElseGet(() -> notFoundContent(createSnapshotRequest));
  }

  private static Content notFoundContent(CreateSnapshotRequest createSnapshotRequest) {
    LOGGER.info(SOURCE_NOT_FOUND_MESSAGE, createSnapshotRequest.approvalIdentifier());
    return new NotFoundContent();
  }

  private static Content toContent(SourceResponse sourceResponse) {
    return FetchedContent.create(sourceResponse.contentType(), sourceResponse.body());
  }
}
