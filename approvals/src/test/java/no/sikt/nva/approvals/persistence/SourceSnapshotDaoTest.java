package no.sikt.nva.approvals.persistence;

import static no.sikt.nva.approvals.utils.TestUtils.randomSourceSnapshot;
import static nva.commons.core.attempt.Try.attempt;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.node.ObjectNode;
import no.sikt.nva.approvals.persistence.SourceSnapshotDao.ContentStatus;
import no.unit.nva.commons.json.JsonUtils;
import org.junit.jupiter.api.Test;

class SourceSnapshotDaoTest {

  @Test
  void shouldThrowWhenStoredValueIsNotAKnownContentStatus() {
    assertThrows(IllegalArgumentException.class, () -> ContentStatus.fromValue("Missing"));
  }

  @Test
  void shouldReadSnapshotStoredWithoutContentStatusAsFetchedContent() {
    var snapshot = randomSourceSnapshot();
    var stored = readStored(withoutContentStatus(SourceSnapshotDao.fromSourceSnapshot(snapshot)));

    assertThat(stored.toChange().content(), equalTo(snapshot.content()));
  }

  private static String withoutContentStatus(SourceSnapshotDao dao) {
    var item =
        (ObjectNode)
            attempt(() -> JsonUtils.dtoObjectMapper.readTree(dao.toJsonString())).orElseThrow();
    item.remove("contentStatus");
    return item.toString();
  }

  private static SourceSnapshotDao readStored(String item) {
    return attempt(() -> JsonUtils.dtoObjectMapper.readValue(item, SourceSnapshotDao.class))
        .orElseThrow();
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
