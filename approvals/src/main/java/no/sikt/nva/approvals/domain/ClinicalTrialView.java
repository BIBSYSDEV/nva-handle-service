package no.sikt.nva.approvals.domain;

import static java.util.Objects.nonNull;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonSubTypes.Type;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.util.List;
import no.unit.nva.identifiers.OrganizationIdentifier;
import no.unit.nva.identifiers.PersonIdentifier;

@JsonTypeName(ClinicalTrialView.TYPE)
public record ClinicalTrialView(
    String identifier,
    String title,
    String modified,
    List<Status> statuses,
    List<Event> events,
    List<Sponsor> sponsors,
    List<TrialSite> trialSites,
    List<Participant> participants)
    implements SourceView {

  public static final String TYPE = "ClinicalTrialView";
  private static final String TYPE_PROPERTY = "type";

  public ClinicalTrialView {
    statuses = emptyIfNull(statuses);
    events = emptyIfNull(events);
    sponsors = emptyIfNull(sponsors);
    trialSites = emptyIfNull(trialSites);
    participants = emptyIfNull(participants);
  }

  @Override
  public String type() {
    return TYPE;
  }

  private static <T> List<T> emptyIfNull(List<T> list) {
    return nonNull(list) ? list : List.of();
  }

  @JsonTypeInfo(use = Id.NAME, property = TYPE_PROPERTY, defaultImpl = Status.class)
  @JsonTypeName("Status")
  public record Status(
      String region, @JsonDeserialize(using = JsonLdLiteralDeserializer.class) String status) {}

  public record Event(String type, String region, String date) {}

  @JsonTypeInfo(use = Id.NAME, property = TYPE_PROPERTY, defaultImpl = Sponsor.class)
  @JsonTypeName("Sponsor")
  public record Sponsor(String name) {}

  @JsonTypeInfo(use = Id.NAME, property = TYPE_PROPERTY, defaultImpl = TrialSite.class)
  @JsonTypeName("TrialSite")
  public record TrialSite(
      Organization organization, String departmentName, Investigator investigator) {}

  @JsonTypeInfo(use = Id.NAME, property = TYPE_PROPERTY, defaultImpl = Organization.class)
  @JsonTypeName("Organization")
  public record Organization(OrganizationIdentifier identifier) {}

  @JsonTypeInfo(use = Id.NAME, property = TYPE_PROPERTY, defaultImpl = Investigator.class)
  @JsonTypeName("Investigator")
  public record Investigator(
      Person person, String title, String firstName, String lastName, String department) {}

  @JsonTypeInfo(use = Id.NAME, property = TYPE_PROPERTY, defaultImpl = ProjectParticipant.class)
  @JsonSubTypes({@Type(ProjectManager.class), @Type(ProjectParticipant.class)})
  public sealed interface Participant permits ProjectManager, ProjectParticipant {}

  @JsonTypeName("ProjectManager")
  public record ProjectManager(
      Person person,
      String firstName,
      String lastName,
      String fullName,
      Organization organization,
      String organizationName)
      implements Participant {}

  @JsonTypeName("ProjectParticipant")
  public record ProjectParticipant(
      Person person,
      String firstName,
      String lastName,
      String fullName,
      Organization organization,
      String organizationName,
      String position,
      String academicDegree,
      String projectRole)
      implements Participant {}

  @JsonTypeInfo(use = Id.NAME, property = TYPE_PROPERTY, defaultImpl = Person.class)
  @JsonTypeName("Person")
  public record Person(PersonIdentifier identifier) {}
}
