package io.github.ggaleano47.coverage.api;

import io.github.ggaleano47.coverage.domain.CoverageTerms;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.List;

public record IssuePolicyRequest(@NotBlank String policyId, @NotEmpty List<@Valid CoverageRequest> coverages) {

    public record CoverageRequest(@NotBlank String product, @NotBlank String code, @NotNull @Positive BigDecimal limit) {
    }

    List<CoverageTerms> terms() {
        return coverages.stream().map(c -> new CoverageTerms(c.product(), c.code(), c.limit())).toList();
    }
}
