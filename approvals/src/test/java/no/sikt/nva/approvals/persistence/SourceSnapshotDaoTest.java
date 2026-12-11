package no.sikt.nva.approvals.persistence;

import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshot;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertThrows;

import no.sikt.nva.approvals.persistence.SourceSnapshotDao.ContentStatus;
import org.junit.jupiter.api.Test;

class SourceSnapshotDaoTest {

  @Test
  void shouldThrowWhenStoredValueIsNotAKnownContentStatus() {
    assertThrows(IllegalArgumentException.class, () -> ContentStatus.fromValue("Missing"));
  }

  @Test
  void shouldReadSnapshotStoredWithoutContentStatusAsFetchedContent() {
    var snapshot = randomSourceSnapshot();
    var stored = withContentStatus(SourceSnapshotDao.fromSourceSnapshot(snapshot), null);

    assertThat(stored.toChange().content(), equalTo(snapshot.content()));
  }

  private static SourceSnapshotDao withContentStatus(
      SourceSnapshotDao dao, ContentStatus contentStatus) {
    return new SourceSnapshotDao(
        dao.identifier(),
        dao.approvalIdentifier(),
        dao.customerIdentifier(),
        dao.clientIdentifier(),
        dao.activity(),
        dao.eventIdentifier(),
        dao.cloudEventIdentifier(),
        dao.source(),
        dao.contentType(),
        dao.body(),
        dao.contentHash(),
        contentStatus,
        dao.createdDate());
  }
}
