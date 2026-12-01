package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;
import java.util.Set;
import no.unit.nva.commons.json.JsonUtils;

public record FramedSource(
    String title, Set<SourcePerson> persons, Set<SourceOrganization> organizations) {

  private static final String PARSING_INDEX_DOCUMENT_MESSAGE =
      "Failed to parse FramedSource from json";

  public static FramedSource fromJson(String json) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readValue(json, FramedSource.class))
        .orElseThrow(failure -> new IllegalArgumentException(PARSING_INDEX_DOCUMENT_MESSAGE));
  }

  public record SourcePerson(@JsonProperty("personId") URI id, String firstName, String lastName) {

    public String name() {
      return "%s %s".formatted(firstName, lastName);
    }
  }

  public record SourceOrganization(@JsonProperty("organizationId") URI id, String name) {}
}
