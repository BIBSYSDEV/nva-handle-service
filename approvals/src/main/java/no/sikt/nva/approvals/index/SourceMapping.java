package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.apicatalog.jsonld.JsonLdError;
import com.apicatalog.jsonld.JsonLdErrorCode;
import com.apicatalog.jsonld.document.Document;
import com.apicatalog.jsonld.document.JsonDocument;
import com.apicatalog.jsonld.loader.DocumentLoaderOptions;
import java.io.StringReader;
import java.net.URI;
import java.nio.file.Path;
import java.util.Set;
import nva.commons.core.ioutils.IoUtils;

record SourceMapping(
    String name,
    Set<URI> contexts,
    Document contextDocument,
    Document indexFrame,
    Document viewFrame) {

  private static final String UNKNOWN_CONTEXT_MESSAGE = "Context %s is not part of the mapping";

  static SourceMapping fromResources(
      String name,
      Set<URI> contexts,
      String contextFile,
      String indexFrameFile,
      String viewFrameFile) {
    return new SourceMapping(
        name,
        contexts,
        readDocument(contextFile),
        readDocument(indexFrameFile),
        readDocument(viewFrameFile));
  }

  Document loadContext(URI context, DocumentLoaderOptions options) throws JsonLdError {
    if (contexts.contains(context)) {
      return contextDocument;
    }
    throw new JsonLdError(
        JsonLdErrorCode.LOADING_DOCUMENT_FAILED, UNKNOWN_CONTEXT_MESSAGE.formatted(context));
  }

  private static Document readDocument(String fileName) {
    return attempt(() -> IoUtils.stringFromResources(Path.of(fileName)))
        .map(StringReader::new)
        .map(JsonDocument::of)
        .orElseThrow();
  }
}
