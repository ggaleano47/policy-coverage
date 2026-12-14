package io.github.ggaleano47.coverage.application;

public class PolicyAlreadyExistsException extends RuntimeException {

    public PolicyAlreadyExistsException(String policyId) {
        super("Policy %s already exists".formatted(policyId));
    }
}
