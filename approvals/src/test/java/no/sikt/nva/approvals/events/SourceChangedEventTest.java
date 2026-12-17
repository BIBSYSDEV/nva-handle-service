package no.sikt.nva.approvals.events;

import static no.sikt.nva.approvals.utils.TestUtils.randomAgent;
import static no.sikt.nva.approvals.utils.TestUtils.randomHandle;
import static no.sikt.nva.approvals.utils.TestUtils.randomTimestamp;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static no.unit.nva.testutils.RandomDataGenerator.randomUri;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import no.sikt.nva.approvals.domain.Agent;
import no.sikt.nva.approvals.domain.Handle;
import no.unit.nva.identifiers.CustomerIdentifier;
import org.junit.jupiter.api.Test;

class SourceChangedEventTest {

  private static final String SORTABLE_TIMESTAMP_PREFIX = "%012x-";
  private static final String CLOUD_EVENT_ID = "9c1a0e2e-0a6e-4a2e-9d9f-1f1b2c3d4e5f";
  private static final URI HANDLE_URI = URI.create("https://hdl.handle.net/11250/3141592");
  private static final UUID CUSTOMER_ID = UUID.fromString("7b0f4a3c-2d1e-4f5a-8b6c-9d0e1f2a3b4c");
  private static final Instant EVENT_TIMESTAMP = Instant.parse("2026-01-02T03:04:05.006Z");
  private static final String EXPECTED_EVENT_ID =
      "019b7ca98c8e-19df9f05-fafc-3f14-9e8c-e9cca9ac11d1";

  @Test
  void shouldKeepIdentifierStableForKnownEvent() {
    var agent = new Agent(new CustomerIdentifier(CUSTOMER_ID), randomString());

    var event =
        SourceChangedEvent.create(
            CLOUD_EVENT_ID, randomUri(), new Handle(HANDLE_URI), EVENT_TIMESTAMP, agent);

    assertThat(event.identifier().toString(), equalTo(EXPECTED_EVENT_ID));
  }

  @Test
  void shouldCreateSameIdentifierWhenEventIsRedelivered() {
    var cloudEventIdentifier = randomString();
    var source = randomUri();
    var handle = randomHandle();
    var timestamp = randomTimestamp();
    var agent = randomAgent();

    var first = SourceChangedEvent.create(cloudEventIdentifier, source, handle, timestamp, agent);
    var redelivered =
        SourceChangedEvent.create(cloudEventIdentifier, source, handle, timestamp, agent);

    assertThat(redelivered.identifier(), equalTo(first.identifier()));
  }

  @Test
  void shouldCreateDifferentIdentifiersForSameEventIdentifierOnDifferentHandles() {
    var cloudEventIdentifier = randomString();
    var timestamp = randomTimestamp();
    var agent = randomAgent();

    var first =
        SourceChangedEvent.create(
            cloudEventIdentifier, randomUri(), randomHandle(), timestamp, agent);
    var second =
        SourceChangedEvent.create(
            cloudEventIdentifier, randomUri(), randomHandle(), timestamp, agent);

    assertThat(second.identifier(), not(equalTo(first.identifier())));
  }

  @Test
  void shouldCreateDifferentIdentifiersForSameEventIdentifierOnDifferentCustomers() {
    var cloudEventIdentifier = randomString();
    var handle = randomHandle();
    var timestamp = randomTimestamp();

    var first =
        SourceChangedEvent.create(
            cloudEventIdentifier, randomUri(), handle, timestamp, randomAgent());
    var second =
        SourceChangedEvent.create(
            cloudEventIdentifier, randomUri(), handle, timestamp, randomAgent());

    assertThat(second.identifier(), not(equalTo(first.identifier())));
  }

  @Test
  void shouldPlaceEventTimestampInIdentifier() {
    var timestamp = randomTimestamp();

    var event =
        SourceChangedEvent.create(
            randomString(), randomUri(), randomHandle(), timestamp, randomAgent());

    assertThat(
        event.identifier().toString(),
        startsWith(SORTABLE_TIMESTAMP_PREFIX.formatted(timestamp.toEpochMilli())));
  }
}
