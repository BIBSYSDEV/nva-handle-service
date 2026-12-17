package no.sikt.nva.approvals.index;

import java.util.List;
import nva.commons.core.StringUtils;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.opensearch._types.query_dsl.BoolQuery;
import org.opensearch.client.opensearch._types.query_dsl.MatchQuery;
import org.opensearch.client.opensearch._types.query_dsl.Operator;
import org.opensearch.client.opensearch._types.query_dsl.Query;
import org.opensearch.client.util.ObjectBuilder;

final class SearchQueryFactory {

  private static final String FREE_TEXT_FIELD = "freeText";
  private static final String AUTOMATIC_FUZZINESS = "AUTO";
  private static final float EXACT_MATCH_BOOST = 1000f;
  private static final String PERSONS_PATH = "persons";
  private static final String PERSONS_ID_FIELD = "persons.id";
  private static final String ORGANIZATIONS_PATH = "organizations";
  private static final String ORGANIZATIONS_ID_FIELD = "organizations.id";
  private static final String IDENTIFIERS_FIELD = "identifiers";
  private static final String HANDLE_FIELD = "handle";

  private SearchQueryFactory() {}

  static ObjectBuilder<BoolQuery> toBoolQuery(
      BoolQuery.Builder bool, String freeText, List<SearchFilter> filters) {
    bool.must(must -> freeTextQuery(must, freeText));
    filters.forEach(filter -> bool.filter(clause -> filterQuery(clause, filter)));
    return bool;
  }

  private static ObjectBuilder<Query> freeTextQuery(Query.Builder builder, String freeText) {
    return StringUtils.isBlank(freeText)
        ? builder.matchAll(matchAll -> matchAll)
        : builder.bool(
            bool ->
                bool.must(must -> fuzzyMatchDecidingHits(must, freeText))
                    .should(should -> exactMatchScoreBonus(should, freeText)));
  }

  private static ObjectBuilder<Query> fuzzyMatchDecidingHits(
      Query.Builder builder, String freeText) {
    return builder.match(match -> freeTextMatch(match, freeText).fuzziness(AUTOMATIC_FUZZINESS));
  }

  private static ObjectBuilder<Query> exactMatchScoreBonus(Query.Builder builder, String freeText) {
    return builder.constantScore(
        constantScore ->
            constantScore
                .filter(filter -> filter.match(match -> freeTextMatch(match, freeText)))
                .boost(EXACT_MATCH_BOOST));
  }

  private static MatchQuery.Builder freeTextMatch(MatchQuery.Builder match, String freeText) {
    return match.field(FREE_TEXT_FIELD).query(FieldValue.of(freeText)).operator(Operator.And);
  }

  private static ObjectBuilder<Query> filterQuery(Query.Builder builder, SearchFilter filter) {
    return switch (filter) {
      case PersonFilter person ->
          nestedTerm(builder, PERSONS_PATH, PERSONS_ID_FIELD, person.value());
      case OrganizationFilter organization ->
          nestedTerm(builder, ORGANIZATIONS_PATH, ORGANIZATIONS_ID_FIELD, organization.value());
      case IdentifierFilter identifier -> term(builder, IDENTIFIERS_FIELD, identifier.value());
      case HandleFilter handle -> term(builder, HANDLE_FIELD, handle.value());
    };
  }

  private static ObjectBuilder<Query> nestedTerm(
      Query.Builder builder, String path, String field, String value) {
    return builder.nested(nested -> nested.path(path).query(inner -> term(inner, field, value)));
  }

  private static ObjectBuilder<Query> term(Query.Builder builder, String field, String value) {
    return builder.term(inner -> inner.field(field).value(FieldValue.of(value)));
  }
}
