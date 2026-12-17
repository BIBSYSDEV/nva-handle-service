package no.sikt.nva.approvals.domain;

import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ViewStatusTest {

  @Test
  void shouldThrowWhenStoredValueIsNotAKnownStatus() {
    assertThrows(IllegalArgumentException.class, () -> ViewStatus.fromValue("Gone"));
  }
}
