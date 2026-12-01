package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.apicatalog.jsonld.document.Document;
import com.apicatalog.jsonld.document.JsonDocument;
import com.apicatalog.jsonld.loader.DocumentLoaderOptions;
import java.io.StringReader;
import java.net.URI;
import java.nio.file.Path;
import nva.commons.core.ioutils.IoUtils;

record SourceMapping(
    String name, Document contextDocument, Document indexFrame, Document viewFrame) {

  static SourceMapping fromResources(
      String name, String contextFile, String indexFrameFile, String viewFrameFile) {
    return new SourceMapping(
        name, readDocument(contextFile), readDocument(indexFrameFile), readDocument(viewFrameFile));
  }

  Document loadContext(URI context, DocumentLoaderOptions options) {
    return contextDocument;
  }

  private static Document readDocument(String fileName) {
    return attempt(() -> IoUtils.stringFromResources(Path.of(fileName)))
        .map(StringReader::new)
        .map(JsonDocument::of)
        .orElseThrow();
  }
}
