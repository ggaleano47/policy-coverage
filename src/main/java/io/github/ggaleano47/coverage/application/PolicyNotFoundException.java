package io.github.ggaleano47.coverage.application;

public class PolicyNotFoundException extends RuntimeException {

    public PolicyNotFoundException(String policyId) {
        super("Policy %s does not exist".formatted(policyId));
    }
}
