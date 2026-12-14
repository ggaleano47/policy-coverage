package io.github.ggaleano47.coverage.application;

import io.github.ggaleano47.coverage.domain.Claim;

/** Port: remembers which claims were already paid, so a retried claim is paid once. */
public interface ProcessedClaims {

    boolean contains(Claim claim);

    void remember(Claim claim);

    /** The same claim id can exist in two policies, so the key includes the policy. */
    static String keyOf(Claim claim) {
        return claim.policyId() + '/' + claim.claimId();
    }
}
