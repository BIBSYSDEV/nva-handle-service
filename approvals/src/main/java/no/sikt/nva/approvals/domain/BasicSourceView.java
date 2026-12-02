package no.sikt.nva.approvals.domain;

import com.fasterxml.jackson.annotation.JsonTypeName;

@JsonTypeName("BasicSourceView")
public record BasicSourceView(String identifier, String title) implements SourceView {}
