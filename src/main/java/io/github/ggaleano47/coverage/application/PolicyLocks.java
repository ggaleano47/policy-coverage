package io.github.ggaleano47.coverage.application;

import java.util.function.Supplier;

/** Port: serializes the operations on one policy, and on two policies for a transfer. */
public interface PolicyLocks {

    <T> T withLock(String policyId, Supplier<T> action);

    void withLocks(String firstPolicyId, String secondPolicyId, Runnable action);
}
