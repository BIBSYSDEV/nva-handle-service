package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.net.URI;
import java.util.Set;
import no.unit.nva.commons.json.JsonUtils;

public record IndexFraming(
    String title, Set<SourcePerson> persons, Set<SourceOrganization> organizations) {

  private static final String PARSING_INDEX_DOCUMENT_MESSAGE =
      "Failed to parse IndexFraming from json";

  public static IndexFraming fromJson(String json) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readValue(json, IndexFraming.class))
        .orElseThrow(failure -> new IllegalArgumentException(PARSING_INDEX_DOCUMENT_MESSAGE));
  }

  public record SourcePerson(@JsonAlias("nvaPersonId") URI id, String firstName, String lastName) {

    public String name() {
      return "%s %s".formatted(firstName, lastName);
    }
  }

  public record SourceOrganization(
      @JsonAlias("nvaOrganizationId") URI id, @JsonAlias("departmentName") String name) {}
}
