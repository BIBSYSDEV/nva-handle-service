package no.sikt.nva.approvals.index;

import static no.sikt.nva.approvals.index.IndexFraming.fromJson;
import static no.sikt.nva.approvals.index.SourceDocument.NOT_JSON_OBJECT_MESSAGE;
import static no.sikt.nva.approvals.index.SourceFramer.contentBody;
import static no.sikt.nva.approvals.index.SourceFramer.frame;
import static no.sikt.nva.approvals.index.SourceFramer.isEmpty;
import static no.sikt.nva.approvals.index.SourceFramer.isMissingContent;
import static nva.commons.core.attempt.Try.attempt;

import jakarta.json.JsonObject;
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
      "Framing found nothing to index for the mapping of the source";
  private static final String NO_SOURCE_MAPPING_MESSAGE =
      "Indexing approval {} with fallback data, its source has no mapping";
  private static final Logger LOGGER = LoggerFactory.getLogger(IndexDocumentGenerator.class);

  private final SourceMappingResolver sourceMappingResolver;

  public IndexDocumentGenerator(SourceMappingResolver sourceMappingResolver) {
    this.sourceMappingResolver = sourceMappingResolver;
  }

  public IndexDocument generate(SourceSnapshot snapshot, Approval approval)
      throws IndexDocumentGeneratorException {
    if (isMissingContent(snapshot)) {
      throw new IndexDocumentGeneratorException(EMPTY_SNAPSHOT_MESSAGE);
    }
    var document =
        contentBody(snapshot)
            .flatMap(SourceDocument::parse)
            .orElseThrow(
                () ->
                    new IndexDocumentGeneratorException(
                        NOT_JSON_OBJECT_MESSAGE.formatted(snapshot.approvalIdentifier())));
    var mapping = sourceMappingResolver.resolve(approval.customerIdentifier(), snapshot.source());
    if (mapping.isPresent()) {
      return framedIndexDocument(snapshot, document, mapping.get(), approval);
    }
    LOGGER.info(NO_SOURCE_MAPPING_MESSAGE, snapshot.approvalIdentifier());
    return IndexDocument.create(unmappedSource(document), approval);
  }

  private static IndexFraming unmappedSource(SourceDocument document) {
    var title = new FallbackSourceReader(document).title().orElse(null);
    return new IndexFraming(title, Set.of(), Set.of());
  }

  private static IndexDocument framedIndexDocument(
      SourceSnapshot snapshot, SourceDocument document, SourceMapping mapping, Approval approval)
      throws IndexDocumentGeneratorException {
    return attempt(() -> frame(document, mapping, mapping.indexFrame()))
        .map(IndexDocumentGenerator::requireFramedContent)
        .map(framed -> fromJson(framed.toString()))
        .map(indexFraming -> IndexDocument.create(indexFraming, approval))
        .orElseThrow(failure -> framingException(snapshot, failure));
  }

  private static JsonObject requireFramedContent(JsonObject framed) {
    if (isEmpty(framed)) {
      throw new IllegalStateException(NOTHING_FRAMED_MESSAGE);
    }
    return framed;
  }

  private static IndexDocumentGeneratorException framingException(
      SourceSnapshot snapshot, Failure<?> failure) {
    return new IndexDocumentGeneratorException(
        FRAMING_FAILED_MESSAGE.formatted(snapshot.approvalIdentifier()), failure.getException());
  }
}
