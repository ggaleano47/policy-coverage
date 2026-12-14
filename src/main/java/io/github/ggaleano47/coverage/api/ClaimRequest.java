package io.github.ggaleano47.coverage.api;

import io.github.ggaleano47.coverage.domain.Claim;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public record ClaimRequest(
        @NotBlank String claimId,
        @NotBlank String policyId,
        @NotBlank String coverageCode,
        @NotNull @Positive BigDecimal amount) {

    Claim toClaim() {
        return new Claim(claimId, policyId, coverageCode, amount);
    }
}
