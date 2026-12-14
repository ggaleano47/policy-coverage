package io.github.ggaleano47.coverage.domain;

public class CoverageNotFoundException extends RuntimeException {

    public CoverageNotFoundException(String policyId, String code) {
        super("Policy %s has no coverage %s".formatted(policyId, code));
    }
}
