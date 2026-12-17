package no.sikt.nva.approvals.index;

import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import no.unit.nva.commons.json.JsonUtils;
import nva.commons.core.StringUtils;

public record IndexFraming(
    String title, Set<SourcePerson> persons, Set<SourceOrganization> organizations) {

  private static final String PARSING_INDEX_DOCUMENT_MESSAGE =
      "Failed to parse IndexFraming from json";
  private static final String ORGANIZATIONS_FIELD = "organizations";
  private static final String TYPE_FIELD = "type";
  private static final String ORGANIZATION_TYPE = "Organization";

  public IndexFraming {
    persons = Objects.nonNull(persons) ? persons : Set.of();
    organizations = Objects.nonNull(organizations) ? organizations : Set.of();
  }

  public static IndexFraming fromJson(String json) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readTree(json))
        .map(SourceFramer::withSingleTexts)
        .map(IndexFraming::withNestedOrganizationsAsList)
        .map(framed -> JsonUtils.dtoObjectMapper.treeToValue(framed, IndexFraming.class))
        .orElseThrow(failure -> new IllegalArgumentException(PARSING_INDEX_DOCUMENT_MESSAGE));
  }

  private static JsonNode withNestedOrganizationsAsList(JsonNode framed) {
    if (framed.path(ORGANIZATIONS_FIELD) instanceof ObjectNode nestedOrganizations) {
      var organizations = JsonUtils.dtoObjectMapper.createArrayNode();
      nestedOrganizations.findParents(TYPE_FIELD).stream()
          .filter(node -> ORGANIZATION_TYPE.equals(node.path(TYPE_FIELD).asText()))
          .distinct()
          .forEach(organizations::add);
      ((ObjectNode) framed).set(ORGANIZATIONS_FIELD, organizations);
    }
    return framed;
  }

  public record SourcePerson(
      @JsonAlias("nvaPersonId") URI id, String firstName, String lastName, String fullName) {

    public String name() {
      return StringUtils.isNotBlank(fullName) ? fullName : nameFromParts();
    }

    private String nameFromParts() {
      var parts = Stream.of(firstName, lastName).filter(StringUtils::isNotBlank).toList();
      return parts.isEmpty() ? null : String.join(" ", parts);
    }
  }

  public record SourceOrganization(
      @JsonAlias("nvaOrganizationId") URI id, @JsonAlias("departmentName") String name) {}
}
