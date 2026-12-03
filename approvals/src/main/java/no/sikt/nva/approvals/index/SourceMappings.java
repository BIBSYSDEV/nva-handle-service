package no.sikt.nva.approvals.index;

import java.util.Map;
import java.util.Optional;

final class SourceMappings {

  static final String CTIS_CLINICAL_TRIAL = "ctis-clinical-trial";
  private static final Map<String, SourceMapping> MAPPINGS =
      Map.of(
          CTIS_CLINICAL_TRIAL,
          SourceMapping.fromResources(
              CTIS_CLINICAL_TRIAL,
              "sources/ctis/clinical-trial-context.json",
              "sources/ctis/clinical-trial-index-frame.json",
              "sources/ctis/clinical-trial-view-frame.json"));

  private SourceMappings() {}

  static Optional<SourceMapping> named(String name) {
    return Optional.ofNullable(MAPPINGS.get(name));
  }
}
