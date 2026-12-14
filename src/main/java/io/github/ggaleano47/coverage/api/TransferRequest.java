package io.github.ggaleano47.coverage.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public record TransferRequest(
        @NotBlank String fromPolicyId,
        @NotBlank String toPolicyId,
        @NotBlank String coverageCode,
        @NotNull @Positive BigDecimal amount) {
}
