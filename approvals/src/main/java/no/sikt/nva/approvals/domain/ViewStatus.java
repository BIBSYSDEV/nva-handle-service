package no.sikt.nva.approvals.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Arrays;

/** Views stored before a source could be removed have no status and are live. */
public enum ViewStatus {
  LIVE("Live"),
  REMOVED("Removed");

  private static final String UNKNOWN_STATUS_MESSAGE =
      "Unknown view status, expected Live or Removed";

  private final String value;

  ViewStatus(String value) {
    this.value = value;
  }

  @JsonCreator
  public static ViewStatus fromValue(String value) {
    return Arrays.stream(values())
        .filter(status -> status.value.equals(value))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException(UNKNOWN_STATUS_MESSAGE));
  }

  @JsonValue
  public String getValue() {
    return value;
  }
}
