package io.github.ggaleano47.coverage.api;

import io.github.ggaleano47.coverage.application.ClaimResult;

public record ClaimResponse(String claimId, ClaimResult result) {
}
