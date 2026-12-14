package io.github.ggaleano47.coverage.domain;

import java.math.BigDecimal;

/** What a policy covers when it is issued: a product, a coverage code and its limit. */
public record CoverageTerms(String product, String code, BigDecimal limit) {
}
