package io.github.ggaleano47.coverage.domain;

import java.math.BigDecimal;

/** A request to pay {@code amount} from one coverage of a policy. {@code claimId} makes retries safe. */
public record Claim(String claimId, String policyId, String coverageCode, BigDecimal amount) {

    public Claim {
        if (claimId == null || claimId.isBlank() || policyId == null || policyId.isBlank()
                || coverageCode == null || coverageCode.isBlank()) {
            throw new IllegalArgumentException("claimId, policyId and coverageCode are required");
        }
        amount = Money.positive(amount, "amount");
    }
}
