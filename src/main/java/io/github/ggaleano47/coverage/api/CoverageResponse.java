package io.github.ggaleano47.coverage.api;

import io.github.ggaleano47.coverage.domain.Coverage;
import java.math.BigDecimal;

public record CoverageResponse(String product, String code, BigDecimal limit, BigDecimal paid, BigDecimal available) {

    static CoverageResponse from(Coverage coverage) {
        return new CoverageResponse(coverage.product(), coverage.code(), coverage.limit(), coverage.paid(),
                coverage.available());
    }
}
