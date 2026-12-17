package no.sikt.nva.approvals.persistence;

import static java.util.UUID.randomUUID;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.PK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.SK0;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.STRING;
import static no.sikt.nva.approvals.persistence.DynamoDbConstants.documentTableSchema;
import static no.sikt.nva.approvals.persistence.DynamoDbLocal.dynamoDBLocal;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import no.sikt.nva.approvals.domain.BasicSourceView;
import no.sikt.nva.approvals.domain.ClinicalTrialView;
import no.sikt.nva.approvals.domain.ClinicalTrialView.Event;
import no.sikt.nva.approvals.domain.ClinicalTrialView.Investigator;
import no.sikt.nva.approvals.domain.ClinicalTrialView.Organization;
import no.sikt.nva.approvals.domain.ClinicalTrialView.Person;
import no.sikt.nva.approvals.domain.ClinicalTrialView.ProjectManager;
import no.sikt.nva.approvals.domain.ClinicalTrialView.ProjectParticipant;
import no.sikt.nva.approvals.domain.ClinicalTrialView.Sponsor;
import no.sikt.nva.approvals.domain.ClinicalTrialView.Status;
import no.sikt.nva.approvals.domain.ClinicalTrialView.TrialSite;
import no.sikt.nva.approvals.domain.SourceViewUpdate;
import no.sikt.nva.approvals.domain.StoredSourceView;
import no.sikt.nva.approvals.domain.ViewStatus;
import no.unit.nva.commons.json.JsonUtils;
import no.unit.nva.identifiers.OrganizationIdentifier;
import no.unit.nva.identifiers.PersonIdentifier;
import no.unit.nva.identifiers.SortableIdentifier;
import nva.commons.core.Environment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.document.EnhancedDocument;

class DynamoDbSourceViewRepositoryTest {

  private static final Environment ENVIRONMENT = new Environment();
  private static final String TABLE = ENVIRONMENT.readEnv(DynamoDbConstants.TABLE);
  private static final Instant NEWER_SNAPSHOT = Instant.parse("2026-11-20T12:00:00Z");
  private static final Instant OLDER_SNAPSHOT = NEWER_SNAPSHOT.minusSeconds(3600);
  private static final Instant RECOVERED_SNAPSHOT = NEWER_SNAPSHOT.plusSeconds(3600);
  private static final Instant FIRST_SAVE = Instant.parse("2026-11-20T13:00:00Z");
  private static final Instant SECOND_SAVE = FIRST_SAVE.plusSeconds(60);
  private static final int VIEW_VERSION = 1;
  private static final String TYPE = "type";
  private static final String UNKNOWN_VIEW_TYPE = "UnknownView";
  private static final String UNREADABLE_ITEM_TEMPLATE =
      """
      {"type": "SourceView", "approvalIdentifier": "%s", "snapshotIdentifier": "not-valid"}
      """;

  private DynamoDbLocal dynamoDbLocal;
  private SourceViewRepository repository;
  private UUID approvalIdentifier;

  @BeforeEach
  void setUp() {
    dynamoDbLocal = dynamoDBLocal(TABLE);
    repository = repositoryAt(FIRST_SAVE);
    approvalIdentifier = randomUUID();
  }

  @AfterEach
  void tearDown() {
    dynamoDbLocal.cleanTable(TABLE);
  }

  @Test
  void shouldFindSavedSourceView() {
    var update = update(NEWER_SNAPSHOT, VIEW_VERSION);

    assertTrue(repository.save(update));
    assertEquals(Optional.of(stored(update, FIRST_SAVE, FIRST_SAVE)), find());
  }

  @Test
  void shouldKeepEveryFieldOfSourceViewWhenStoredAndRead() {
    var update =
        new SourceViewUpdate(
            approvalIdentifier,
            SortableIdentifier.create(NEWER_SNAPSHOT, randomUUID()),
            VIEW_VERSION,
            fullClinicalTrialView());

    repository.save(update);

    assertEquals(Optional.of(update.view()), find().map(StoredSourceView::view));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "A value")
  void shouldReadBackStoredBasicSourceView(String value) {
    var update =
        new SourceViewUpdate(
            approvalIdentifier,
            SortableIdentifier.create(NEWER_SNAPSHOT, randomUUID()),
            VIEW_VERSION,
            new BasicSourceView(value, value));

    repository.save(update);

    assertEquals(Optional.of(update.view()), find().map(StoredSourceView::view));
  }

  @Test
  void shouldRepairStoredSourceViewThatCanNotBeReadAnymore() {
    var unreadable = update(NEWER_SNAPSHOT, VIEW_VERSION);
    storeWithUnreadableView(unreadable);
    var repaired = withViewVersion(unreadable, VIEW_VERSION);

    assertTrue(find().map(StoredSourceView::view).isEmpty());
    assertTrue(repositoryAt(SECOND_SAVE).save(repaired));
    assertEquals(Optional.of(stored(repaired, FIRST_SAVE, SECOND_SAVE)), find());
  }

  @Test
  void shouldNotFindSourceViewWhenStoredItemCanNotBeRead() {
    var unreadableItem =
        EnhancedDocument.builder()
            .json(UNREADABLE_ITEM_TEMPLATE.formatted(approvalIdentifier))
            .put(PK0, ApprovalDao.toDatabaseIdentifier(approvalIdentifier), STRING)
            .put(SK0, SourceViewDao.SORT_KEY, STRING)
            .build();
    enhancedTable().putItem(unreadableItem);

    assertEquals(Optional.empty(), find());
  }

  @Test
  void shouldNotFindSourceViewForApprovalWithoutOne() {
    assertEquals(Optional.empty(), find());
  }

  @Test
  void shouldReplaceSourceViewFromNewerSnapshotAndKeepCreatedDate() {
    repository.save(update(OLDER_SNAPSHOT, VIEW_VERSION));
    var newer = update(NEWER_SNAPSHOT, VIEW_VERSION);

    assertTrue(repositoryAt(SECOND_SAVE).save(newer));
    assertEquals(Optional.of(stored(newer, FIRST_SAVE, SECOND_SAVE)), find());
  }

  @Test
  void shouldNotReplaceSourceViewWithOneFromOlderSnapshot() {
    var newer = update(NEWER_SNAPSHOT, VIEW_VERSION);
    repository.save(newer);

    assertFalse(repositoryAt(SECOND_SAVE).save(update(OLDER_SNAPSHOT, VIEW_VERSION + 1)));
    assertEquals(Optional.of(stored(newer, FIRST_SAVE, FIRST_SAVE)), find());
  }

  @Test
  void shouldReplaceSourceViewOfSameSnapshotWhenViewVersionIsHigher() {
    var stored = update(NEWER_SNAPSHOT, VIEW_VERSION);
    repository.save(stored);
    var upgraded = withViewVersion(stored, VIEW_VERSION + 1);

    assertTrue(repositoryAt(SECOND_SAVE).save(upgraded));
    assertEquals(Optional.of(stored(upgraded, FIRST_SAVE, SECOND_SAVE)), find());
  }

  @Test
  void shouldReplaceSourceViewOfSameSnapshotAndViewVersion() {
    var stored = update(NEWER_SNAPSHOT, VIEW_VERSION);
    repository.save(stored);
    var rebuilt = withViewVersion(stored, VIEW_VERSION);

    assertTrue(repositoryAt(SECOND_SAVE).save(rebuilt));
    assertEquals(Optional.of(stored(rebuilt, FIRST_SAVE, SECOND_SAVE)), find());
  }

  @Test
  void shouldNotReplaceSourceViewOfSameSnapshotWithLowerViewVersion() {
    var stored = update(NEWER_SNAPSHOT, VIEW_VERSION + 1);
    repository.save(stored);

    assertFalse(repositoryAt(SECOND_SAVE).save(withViewVersion(stored, VIEW_VERSION)));
    assertEquals(Optional.of(stored(stored, FIRST_SAVE, FIRST_SAVE)), find());
  }

  @Test
  void shouldMarkStoredSourceViewRemoved() {
    var update = update(OLDER_SNAPSHOT, VIEW_VERSION);
    repository.save(update);

    assertTrue(repositoryAt(SECOND_SAVE).markRemoved(removal(update, NEWER_SNAPSHOT)));
    assertEquals(Optional.of(ViewStatus.REMOVED), find().map(StoredSourceView::status));
  }

  @Test
  void shouldKeepViewWhenStoredSourceViewIsMarkedRemoved() {
    var update = update(OLDER_SNAPSHOT, VIEW_VERSION);
    repository.save(update);

    repositoryAt(SECOND_SAVE).markRemoved(removal(update, NEWER_SNAPSHOT));

    assertEquals(Optional.of(update.view()), find().map(StoredSourceView::view));
  }

  @Test
  void shouldMarkSourceViewLiveAgainWhenItIsSavedAfterRemoval() {
    var update = update(OLDER_SNAPSHOT, VIEW_VERSION);
    repository.save(update);
    repositoryAt(SECOND_SAVE).markRemoved(removal(update, NEWER_SNAPSHOT));

    assertTrue(repositoryAt(SECOND_SAVE).save(update(RECOVERED_SNAPSHOT, VIEW_VERSION)));
    assertEquals(Optional.of(ViewStatus.LIVE), find().map(StoredSourceView::status));
  }

  @Test
  void shouldReadStoredSourceViewWithoutStatusAsLive() {
    var update = update(NEWER_SNAPSHOT, VIEW_VERSION);
    enhancedTable()
        .putItem(
            SourceViewDao.fromSourceViewUpdate(update, null, FIRST_SAVE, FIRST_SAVE)
                .toEnhancedDocument());

    assertEquals(Optional.of(ViewStatus.LIVE), find().map(StoredSourceView::status));
  }

  private SourceViewUpdate removal(SourceViewUpdate update, Instant snapshotTime) {
    return new SourceViewUpdate(
        update.approvalIdentifier(),
        SortableIdentifier.create(snapshotTime, randomUUID()),
        update.viewVersion(),
        update.view());
  }

  private void storeWithUnreadableView(SourceViewUpdate update) {
    var unreadableView = JsonUtils.dtoObjectMapper.createObjectNode().put(TYPE, UNKNOWN_VIEW_TYPE);
    var dao =
        new SourceViewDao(
            update.approvalIdentifier(),
            update.snapshotIdentifier(),
            update.viewVersion(),
            unreadableView,
            ViewStatus.LIVE,
            FIRST_SAVE,
            FIRST_SAVE);
    enhancedTable().putItem(dao.toEnhancedDocument());
  }

  private DynamoDbTable<EnhancedDocument> enhancedTable() {
    return DynamoDbEnhancedClient.builder()
        .dynamoDbClient(dynamoDbLocal.client())
        .build()
        .table(TABLE, documentTableSchema());
  }

  private static ClinicalTrialView fullClinicalTrialView() {
    return new ClinicalTrialView(
        randomString(),
        randomString(),
        randomString(),
        List.of(new Status(randomString(), randomString())),
        List.of(new Event(randomString(), randomString(), randomString())),
        List.of(new Sponsor(randomString())),
        List.of(
            new TrialSite(
                new Organization(new OrganizationIdentifier("1.0.0.0")),
                randomString(),
                new Investigator(
                    new Person(new PersonIdentifier("1")),
                    randomString(),
                    randomString(),
                    randomString(),
                    randomString()))),
        List.of(
            new ProjectManager(
                new Person(new PersonIdentifier("2")),
                randomString(),
                randomString(),
                randomString(),
                new Organization(new OrganizationIdentifier("2.0.0.0")),
                randomString()),
            new ProjectParticipant(
                new Person(new PersonIdentifier("3")),
                randomString(),
                randomString(),
                randomString(),
                new Organization(new OrganizationIdentifier("3.0.0.0")),
                randomString(),
                randomString(),
                randomString(),
                randomString())));
  }

  private SourceViewRepository repositoryAt(Instant now) {
    return new DynamoDbSourceViewRepository(
        dynamoDbLocal.client(), ENVIRONMENT, Clock.fixed(now, ZoneOffset.UTC));
  }

  private Optional<StoredSourceView> find() {
    return repository.find(approvalIdentifier);
  }

  private SourceViewUpdate update(Instant snapshotTime, int viewVersion) {
    return new SourceViewUpdate(
        approvalIdentifier,
        SortableIdentifier.create(snapshotTime, randomUUID()),
        viewVersion,
        clinicalTrialView());
  }

  private static SourceViewUpdate withViewVersion(SourceViewUpdate update, int viewVersion) {
    return new SourceViewUpdate(
        update.approvalIdentifier(), update.snapshotIdentifier(), viewVersion, clinicalTrialView());
  }

  private static StoredSourceView stored(
      SourceViewUpdate update, Instant createdDate, Instant modifiedDate) {
    return new StoredSourceView(
        update.approvalIdentifier(),
        update.snapshotIdentifier(),
        update.viewVersion(),
        update.view(),
        ViewStatus.LIVE,
        createdDate,
        modifiedDate);
  }

  private static ClinicalTrialView clinicalTrialView() {
    return new ClinicalTrialView(
        randomString(), randomString(), null, null, List.of(), List.of(), List.of(), null);
  }
}
