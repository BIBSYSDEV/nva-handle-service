package no.sikt.nva.approvals.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import no.unit.nva.identifiers.SortableIdentifier;
import org.junit.jupiter.api.Test;

class EntityTagTest {

  private static final int REVISION = 1;
  private static final String KIND = "ClinicalTrialView";

  @Test
  void shouldReadVersionFromEntityTagWithoutRevision() {
    var version = SortableIdentifier.next();

    assertEquals(Optional.of(version), EntityTag.toVersion(EntityTag.forVersion(version)));
  }

  @Test
  void shouldNotReadVersionFromEntityTagWithRevision() {
    var version = SortableIdentifier.next();

    var entityTag = EntityTag.forVersionRevisionAndKind(version, REVISION, KIND);

    assertEquals(Optional.empty(), EntityTag.toVersion(entityTag));
  }
}
