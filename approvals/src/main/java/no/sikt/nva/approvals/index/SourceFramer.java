package no.sikt.nva.approvals.index;

import com.apicatalog.jsonld.JsonLd;
import com.apicatalog.jsonld.JsonLdError;
import com.apicatalog.jsonld.document.Document;
import com.apicatalog.jsonld.document.JsonDocument;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;
import java.util.Map.Entry;
import java.util.Optional;
import no.sikt.nva.approvals.domain.FetchedContent;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import nva.commons.core.ioutils.IoUtils;

final class SourceFramer {

  private static final String CONTEXT_KEYWORD = "@context";
  private static final String GRAPH_KEYWORD = "@graph";

  private SourceFramer() {}

  static Optional<String> contentBody(SourceSnapshot snapshot) {
    return snapshot.fetchedContent().map(FetchedContent::body);
  }

  static boolean isMissingContent(SourceSnapshot snapshot) {
    return contentBody(snapshot).isEmpty();
  }

  static JsonObject frame(SourceDocument document, SourceMapping mapping, Document frame)
      throws JsonLdError {
    return JsonLd.frame(JsonDocument.of(IoUtils.stringToStream(document.body())), frame)
        .loader(mapping::loadContext)
        .get();
  }

  static boolean isEmpty(JsonObject framed) {
    return framed.entrySet().stream()
        .allMatch(property -> isContext(property) || isEmptyGraph(property));
  }

  private static boolean isContext(Entry<String, JsonValue> property) {
    return CONTEXT_KEYWORD.equals(property.getKey());
  }

  private static boolean isEmptyGraph(Entry<String, JsonValue> property) {
    return GRAPH_KEYWORD.equals(property.getKey()) && property.getValue().asJsonArray().isEmpty();
  }
}
