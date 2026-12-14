package io.github.ggaleano47.coverage.domain;

import java.math.BigDecimal;

/** The business rule: a coverage never pays out more than it has available. */
public class InsufficientCoverageException extends RuntimeException {

    public InsufficientCoverageException(String policyId, String code, BigDecimal requested, BigDecimal available) {
        super("Coverage %s of policy %s has %s available; %s was requested"
                .formatted(code, policyId, available, requested));
    }
}
