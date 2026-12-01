package no.sikt.nva.approvals.index;

import static no.sikt.nva.approvals.index.IndexFraming.fromJson;
import static no.sikt.nva.approvals.index.SourceFramer.frame;
import static no.sikt.nva.approvals.index.SourceFramer.isEmpty;
import static no.sikt.nva.approvals.index.SourceFramer.isMissingContent;
import static nva.commons.core.attempt.Try.attempt;

import java.util.Set;
import no.sikt.nva.approvals.domain.Approval;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import nva.commons.core.attempt.Failure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class IndexDocumentGenerator {

  private static final String EMPTY_SNAPSHOT_MESSAGE = "Snapshot content is empty";
  private static final String FRAMING_FAILED_MESSAGE = "Framing failed for approval %s";
  private static final String NOTHING_FRAMED_MESSAGE =
      "Source of approval %s has nothing to index for its mapping";
  private static final String NOT_JSON_OBJECT_MESSAGE =
      "Snapshot content of approval %s is not a JSON object";
  private static final String NO_SOURCE_MAPPING_MESSAGE =
      "Indexing approval {} with fallback data, its source has no mapping";
  private static final IndexFraming UNMAPPED_SOURCE = new IndexFraming(null, Set.of(), Set.of());
  private static final Logger LOGGER = LoggerFactory.getLogger(IndexDocumentGenerator.class);

  public IndexDocumentGenerator() {}

  public IndexDocument generate(SourceSnapshot snapshot, Approval approval)
      throws IndexDocumentGeneratorException {
    if (isMissingContent(snapshot)) {
      throw new IndexDocumentGeneratorException(EMPTY_SNAPSHOT_MESSAGE);
    }
    var document =
        SourceDocument.parse(snapshot.content().body())
            .orElseThrow(
                () ->
                    new IndexDocumentGeneratorException(
                        NOT_JSON_OBJECT_MESSAGE.formatted(snapshot.approvalIdentifier())));
    var mapping = SourceMappings.find(document);
    if (mapping.isPresent()) {
      return framedIndexDocument(snapshot, document, mapping.get(), approval);
    }
    LOGGER.info(NO_SOURCE_MAPPING_MESSAGE, snapshot.approvalIdentifier());
    return IndexDocument.create(UNMAPPED_SOURCE, approval);
  }

  private static IndexDocument framedIndexDocument(
      SourceSnapshot snapshot, SourceDocument document, SourceMapping mapping, Approval approval)
      throws IndexDocumentGeneratorException {
    var framed =
        attempt(() -> frame(document, mapping, mapping.indexFrame()))
            .orElseThrow(failure -> framingException(snapshot, failure));
    if (isEmpty(framed)) {
      throw new IndexDocumentGeneratorException(
          NOTHING_FRAMED_MESSAGE.formatted(snapshot.approvalIdentifier()));
    }
    return attempt(() -> IndexDocument.create(fromJson(framed.toString()), approval))
        .orElseThrow(failure -> framingException(snapshot, failure));
  }

  private static IndexDocumentGeneratorException framingException(
      SourceSnapshot snapshot, Failure<?> failure) {
    return new IndexDocumentGeneratorException(
        FRAMING_FAILED_MESSAGE.formatted(snapshot.approvalIdentifier()), failure.getException());
  }
}
