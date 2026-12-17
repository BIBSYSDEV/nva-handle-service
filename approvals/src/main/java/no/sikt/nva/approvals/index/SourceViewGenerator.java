package no.sikt.nva.approvals.index;

import static java.util.Objects.nonNull;
import static no.sikt.nva.approvals.index.SourceDocument.NOT_JSON_OBJECT_MESSAGE;
import static no.sikt.nva.approvals.index.SourceFramer.contentBody;
import static no.sikt.nva.approvals.index.SourceFramer.frame;
import static no.sikt.nva.approvals.index.SourceFramer.isMissingContent;
import static nva.commons.core.attempt.Try.attempt;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.util.Map.Entry;
import java.util.function.Function;
import no.sikt.nva.approvals.domain.BasicSourceView;
import no.sikt.nva.approvals.domain.SourceSnapshot;
import no.sikt.nva.approvals.domain.SourceView;
import no.unit.nva.commons.json.JsonUtils;
import no.unit.nva.identifiers.CustomerIdentifier;
import no.unit.nva.identifiers.OrganizationIdentifier;
import no.unit.nva.identifiers.PersonIdentifier;
import no.unit.nva.identifiers.UriIdentifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SourceViewGenerator {

  public static final int CURRENT_VIEW_VERSION = 1;

  private static final String EMPTY_CONTENT_MESSAGE = "Snapshot content is empty";
  private static final String FRAMING_FAILED_MESSAGE =
      "Could not create source view for approval %s";
  private static final String PROJECT_FIELD = "project";
  private static final String TYPE_FIELD = "type";
  private static final String SPONSORS_FIELD = "sponsors";
  private static final String NAME_FIELD = "name";
  private static final String PROJECT_MANAGER_FIELD = "projectManager";
  private static final String PARTICIPANTS_FIELD = "participants";
  private static final String PROJECT_MANAGER_TYPE = "ProjectManager";
  private static final String PROJECT_PARTICIPANT_TYPE = "ProjectParticipant";
  private static final String ORGANIZATION_NAME_FIELD = "organizationName";
  private static final String FIRST_NAME_FIELD = "firstName";
  private static final String LAST_NAME_FIELD = "lastName";
  private static final String FULL_NAME_FIELD = "fullName";
  private static final String STATUSES_FIELD = "statuses";
  private static final String REGION_FIELD = "region";
  private static final String STATUS_FIELD = "status";
  private static final String NOT_STATUS_PER_REGION_MESSAGE =
      "Expected statuses to be one status per region, but got: %s";
  private static final String TRIAL_SITES_FIELD = "trialSites";
  private static final String ORGANIZATION_FIELD = "organization";
  private static final String INVESTIGATOR_FIELD = "investigator";
  private static final String PERSON_FIELD = "person";
  private static final String ID_FIELD = "id";
  private static final String IDENTIFIER_FIELD = "identifier";
  private static final String NOT_A_CRISTIN_AGENT_MESSAGE =
      "Leaving out {}, {} is not a Cristin URI";
  private static final Logger LOGGER = LoggerFactory.getLogger(SourceViewGenerator.class);

  private final SourceMappingResolver sourceMappingResolver;

  public SourceViewGenerator(SourceMappingResolver sourceMappingResolver) {
    this.sourceMappingResolver = sourceMappingResolver;
  }

  public SourceView generate(SourceSnapshot snapshot, CustomerIdentifier customerIdentifier)
      throws SourceViewGeneratorException {
    if (isMissingContent(snapshot)) {
      throw new SourceViewGeneratorException(EMPTY_CONTENT_MESSAGE);
    }
    var document =
        contentBody(snapshot)
            .flatMap(SourceDocument::parse)
            .orElseThrow(
                () ->
                    new SourceViewGeneratorException(
                        NOT_JSON_OBJECT_MESSAGE.formatted(snapshot.approvalIdentifier())));
    var mapping = sourceMappingResolver.resolve(customerIdentifier, snapshot.source());
    if (mapping.isPresent()) {
      return framedView(snapshot, document, mapping.get());
    }
    return basicView(new FallbackSourceReader(document));
  }

  public boolean hasMapping(SourceSnapshot snapshot, CustomerIdentifier customerIdentifier) {
    return sourceMappingResolver.resolve(customerIdentifier, snapshot.source()).isPresent();
  }

  private static BasicSourceView basicView(FallbackSourceReader reader) {
    return new BasicSourceView(reader.identifier().orElse(null), reader.title().orElse(null));
  }

  private static SourceView framedView(
      SourceSnapshot snapshot, SourceDocument document, SourceMapping mapping)
      throws SourceViewGeneratorException {
    return attempt(() -> frame(document, mapping, mapping.viewFrame()))
        .map(framed -> (ObjectNode) JsonUtils.dtoObjectMapper.readTree(framed.toString()))
        .map(SourceFramer::withSingleTexts)
        .map(SourceViewGenerator::withProjectAtTopLevel)
        .map(SourceViewGenerator::withNestedSponsorsAsList)
        .map(SourceViewGenerator::withStatusesAsList)
        .map(SourceViewGenerator::withProjectManagersAmongParticipants)
        .map(SourceViewGenerator::withAgentIdentifiers)
        .map(view -> JsonUtils.dtoObjectMapper.treeToValue(view, SourceView.class))
        .orElseThrow(
            failure ->
                new SourceViewGeneratorException(
                    FRAMING_FAILED_MESSAGE.formatted(snapshot.approvalIdentifier()),
                    failure.getException()));
  }

  private static ObjectNode withProjectAtTopLevel(ObjectNode view) {
    if (view.remove(PROJECT_FIELD) instanceof ObjectNode project) {
      project.remove(TYPE_FIELD);
      view.setAll(project);
    }
    return view;
  }

  private static ObjectNode withNestedSponsorsAsList(ObjectNode view) {
    if (view.path(SPONSORS_FIELD) instanceof ObjectNode nestedSponsors) {
      var sponsors = JsonUtils.dtoObjectMapper.createArrayNode();
      nestedSponsors.findValues(NAME_FIELD).stream()
          .distinct()
          .forEach(name -> sponsors.addObject().set(NAME_FIELD, name));
      view.set(SPONSORS_FIELD, sponsors);
    }
    return view;
  }

  private static ObjectNode withStatusesAsList(ObjectNode view) {
    var statuses = view.path(STATUSES_FIELD);
    if (statuses instanceof ObjectNode statusPerRegion) {
      view.set(STATUSES_FIELD, toStatusList(statusPerRegion));
    } else if (!statuses.isMissingNode() && !statuses.isNull()) {
      throw new IllegalArgumentException(NOT_STATUS_PER_REGION_MESSAGE.formatted(statuses));
    }
    return view;
  }

  private static ArrayNode toStatusList(ObjectNode statusPerRegion) {
    var statusList = JsonUtils.dtoObjectMapper.createArrayNode();
    statusPerRegion.properties().stream()
        .map(SourceViewGenerator::toStatus)
        .forEach(statusList::add);
    return statusList;
  }

  private static ObjectNode toStatus(Entry<String, JsonNode> regionAndStatus) {
    var status = JsonUtils.dtoObjectMapper.createObjectNode();
    status.put(REGION_FIELD, regionAndStatus.getKey());
    status.set(STATUS_FIELD, regionAndStatus.getValue());
    return status;
  }

  private static ObjectNode withAgentIdentifiers(ObjectNode view) {
    view.path(TRIAL_SITES_FIELD).forEach(SourceViewGenerator::identifyAgentsOfTrialSite);
    view.path(PARTICIPANTS_FIELD).forEach(SourceViewGenerator::identifyAgentsOfParticipant);
    return view;
  }

  private static ObjectNode withProjectManagersAmongParticipants(ObjectNode view) {
    var projectManagers = view.remove(PROJECT_MANAGER_FIELD);
    if (nonNull(projectManagers)) {
      var participants = JsonUtils.dtoObjectMapper.createArrayNode();
      addAllTo(participants, projectManagers, PROJECT_MANAGER_TYPE);
      addAllTo(participants, view.path(PARTICIPANTS_FIELD), PROJECT_PARTICIPANT_TYPE);
      view.set(PARTICIPANTS_FIELD, participants);
    }
    return view;
  }

  private static void addAllTo(ArrayNode participants, JsonNode oneOrSeveral, String type) {
    if (oneOrSeveral instanceof ArrayNode several) {
      several.forEach(one -> addAllTo(participants, one, type));
    } else if (oneOrSeveral instanceof ObjectNode one) {
      participants.add(one.put(TYPE_FIELD, type));
    }
  }

  private static void identifyAgentsOfParticipant(JsonNode projectParticipant) {
    if (projectParticipant instanceof ObjectNode participant) {
      moveFromAgentToParticipant(participant, PERSON_FIELD, FIRST_NAME_FIELD, FIRST_NAME_FIELD);
      moveFromAgentToParticipant(participant, PERSON_FIELD, LAST_NAME_FIELD, LAST_NAME_FIELD);
      moveFromAgentToParticipant(participant, PERSON_FIELD, FULL_NAME_FIELD, FULL_NAME_FIELD);
      moveFromAgentToParticipant(
          participant, ORGANIZATION_FIELD, NAME_FIELD, ORGANIZATION_NAME_FIELD);
      identifyAgentWithId(participant, PERSON_FIELD, PersonIdentifier::fromUri);
      identifyAgentWithId(participant, ORGANIZATION_FIELD, OrganizationIdentifier::fromUri);
    }
  }

  private static void moveFromAgentToParticipant(
      ObjectNode participant, String agentField, String fieldOfAgent, String fieldOfParticipant) {
    if (participant.path(agentField) instanceof ObjectNode agent && agent.has(fieldOfAgent)) {
      participant.set(fieldOfParticipant, agent.remove(fieldOfAgent));
    }
  }

  private static void identifyAgentWithId(
      ObjectNode participant,
      String agentField,
      Function<URI, ? extends UriIdentifier<?>> toIdentifier) {
    if (participant.path(agentField).has(ID_FIELD)) {
      identifyAgent(participant, agentField, toIdentifier);
    } else {
      participant.remove(agentField);
    }
  }

  private static void identifyAgentsOfTrialSite(JsonNode trialSite) {
    identifyAgent(trialSite, ORGANIZATION_FIELD, OrganizationIdentifier::fromUri);
    identifyAgent(trialSite.path(INVESTIGATOR_FIELD), PERSON_FIELD, PersonIdentifier::fromUri);
  }

  private static void identifyAgent(
      JsonNode owner, String agentField, Function<URI, ? extends UriIdentifier<?>> toIdentifier) {
    if (owner instanceof ObjectNode ownerNode
        && ownerNode.path(agentField) instanceof ObjectNode agent) {
      attempt(() -> toIdentifier.apply(URI.create(agent.path(ID_FIELD).asText())))
          .toOptional()
          .ifPresentOrElse(
              identifier -> replaceIdWithIdentifier(agent, identifier),
              () -> leaveOutAgent(ownerNode, agentField));
    }
  }

  private static void replaceIdWithIdentifier(ObjectNode agent, UriIdentifier<?> identifier) {
    agent.remove(ID_FIELD);
    agent.put(IDENTIFIER_FIELD, identifier.value().toString());
  }

  private static void leaveOutAgent(ObjectNode owner, String agentField) {
    var agent = owner.remove(agentField);
    LOGGER.warn(NOT_A_CRISTIN_AGENT_MESSAGE, agentField, agent.path(ID_FIELD).asText());
  }
}
