package io.github.ggaleano47.coverage.application;

/** How a bulk of claims ended: each claim is applied, a duplicate, or rejected by a business rule. */
public record BulkClaimSummary(int applied, int duplicate, int rejected) {
}
