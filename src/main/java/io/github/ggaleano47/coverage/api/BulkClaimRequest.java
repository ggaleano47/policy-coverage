package io.github.ggaleano47.coverage.api;

import io.github.ggaleano47.coverage.domain.Claim;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/** The claims of one policy, sent together. The policy comes from the URL. */
public record BulkClaimRequest(@NotEmpty @Size(max = 1_000) List<@Valid Item> claims) {

    public record Item(@NotBlank String claimId, @NotBlank String coverageCode, @NotNull @Positive BigDecimal amount) {
    }

    List<Claim> toClaims(String policyId) {
        return claims.stream().map(c -> new Claim(c.claimId(), policyId, c.coverageCode(), c.amount())).toList();
    }
}
