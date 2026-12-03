package no.sikt.nva.approvals.domain;

import static java.util.stream.Collectors.toUnmodifiableSet;
import static no.sikt.nva.approvals.utils.TestUtils.randomCustomerIdentifier;
import static no.sikt.nva.approvals.utils.TestUtils.randomIdentifiers;
import static no.unit.nva.testutils.RandomDataGenerator.randomString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import no.sikt.nva.approvals.persistence.ApprovalRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IdentifierPolicyServiceTest {

  private static final String DMP = "DMP";
  private ApprovalRepository approvalRepository;
  private IdentifierPolicyService identifierPolicyService;

  @BeforeEach
  void setup() {
    this.approvalRepository = mock(ApprovalRepository.class);
    this.identifierPolicyService = new IdentifierPolicyServiceImpl(approvalRepository);
  }

  @Test
  void shouldReturnDenyAllPolicyWhenCustomerHasNoPolicy() {
    var customerIdentifier = randomCustomerIdentifier();
    when(approvalRepository.findIdentifierPolicy(customerIdentifier)).thenReturn(Optional.empty());

    assertEquals(
        IdentifierPolicy.DENY_ALL, identifierPolicyService.getIdentifierPolicy(customerIdentifier));
  }

  @Test
  void shouldDisallowAllIdentifierNamesWhenCustomerHasNoPolicy() {
    var customerIdentifier = randomCustomerIdentifier();
    var namedIdentifiers = randomIdentifiers(2);
    var expectedNames =
        namedIdentifiers.stream().map(NamedIdentifier::name).collect(toUnmodifiableSet());
    when(approvalRepository.findIdentifierPolicy(customerIdentifier)).thenReturn(Optional.empty());

    assertEquals(
        expectedNames,
        identifierPolicyService
            .getIdentifierPolicy(customerIdentifier)
            .disallowedNames(namedIdentifiers));
  }

  @Test
  void shouldReturnStoredPolicyWhenCustomerHasPolicy() {
    var customerIdentifier = randomCustomerIdentifier();
    var storedPolicy = new IdentifierPolicy(Set.of(DMP));
    when(approvalRepository.findIdentifierPolicy(customerIdentifier))
        .thenReturn(Optional.of(storedPolicy));

    assertEquals(storedPolicy, identifierPolicyService.getIdentifierPolicy(customerIdentifier));
  }

  @Test
  void shouldReturnNoDisallowedIdentifierNamesWhenAllNamesAreAllowed() {
    var customerIdentifier = randomCustomerIdentifier();
    var namedIdentifier = new NamedIdentifier(DMP, randomString());
    when(approvalRepository.findIdentifierPolicy(customerIdentifier))
        .thenReturn(Optional.of(new IdentifierPolicy(Set.of(DMP))));

    assertTrue(
        identifierPolicyService
            .getIdentifierPolicy(customerIdentifier)
            .disallowedNames(List.of(namedIdentifier))
            .isEmpty());
  }
}
