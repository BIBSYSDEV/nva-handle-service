package no.sikt.nva.approvals.domain;

public sealed interface Content permits FetchedContent, NotFoundContent {}
