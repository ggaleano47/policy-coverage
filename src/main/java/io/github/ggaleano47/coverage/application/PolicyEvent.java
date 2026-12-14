package io.github.ggaleano47.coverage.application;

import io.github.ggaleano47.coverage.domain.PolicySnapshot;
import java.math.BigDecimal;

/**
 * Events sent to the message broker. Each one carries the policy state after the change, as
 * many event-driven systems do, so consumers need no extra lookup.
 */
public sealed interface PolicyEvent {

    String policyId();

    record PolicyIssued(String policyId, PolicySnapshot policy) implements PolicyEvent {
    }

    record ClaimPaid(String claimId, String policyId, String coverageCode, BigDecimal amount, PolicySnapshot policy)
            implements PolicyEvent {
    }
}
