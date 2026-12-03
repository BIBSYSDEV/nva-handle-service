package no.sikt.nva.approvals.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SourceDocumentTest {

  @Test
  void shouldKeepBodyAndParsedObject() {
    var body = "{\"title\": \"A title\"}";

    var document = SourceDocument.parse(body).orElseThrow();

    assertEquals(body, document.body());
    assertEquals("A title", document.json().get("title").textValue());
  }

  @ParameterizedTest
  @ValueSource(strings = {"not json", "[{\"title\": \"Title in array\"}]", "\"text\""})
  void shouldNotParseContentThatIsNotJsonObject(String body) {
    assertTrue(SourceDocument.parse(body).isEmpty());
  }
}
