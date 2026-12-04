package no.sikt.nva.approvals.domain;

import com.fasterxml.jackson.annotation.JsonTypeName;

@JsonTypeName(BasicSourceView.TYPE)
public record BasicSourceView(String identifier, String title) implements SourceView {

  public static final String TYPE = "BasicSourceView";

  @Override
  public String type() {
    return TYPE;
  }
}
