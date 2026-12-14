package io.github.ggaleano47.coverage.infrastructure;

import io.github.ggaleano47.coverage.application.PolicyLocks;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * One {@link ReentrantLock} per policy.
 *
 * <p>With {@code consistentOrder = true} (the default), an operation that needs two policies
 * always locks them in the same global order, by id. That breaks the circular wait, so it
 * cannot deadlock. With {@code false} (profile {@code incident-deadlock}) it locks them in
 * argument order: a coverage transfer A to B and one B to A can each hold one lock and wait
 * forever for the other. See docs/incidents/01-deadlock.md.
 */
public final class ReentrantPolicyLocks implements PolicyLocks {

    private final ConcurrentMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();
    private final boolean consistentOrder;

    public ReentrantPolicyLocks(boolean consistentOrder) {
        this.consistentOrder = consistentOrder;
    }

    @Override
    public <T> T withLock(String policyId, Supplier<T> action) {
        ReentrantLock lock = lockFor(policyId);
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    @Override
    public void withLocks(String firstPolicyId, String secondPolicyId, Runnable action) {
        boolean keepArgumentOrder = !consistentOrder || firstPolicyId.compareTo(secondPolicyId) < 0;
        ReentrantLock first = lockFor(keepArgumentOrder ? firstPolicyId : secondPolicyId);
        ReentrantLock second = lockFor(keepArgumentOrder ? secondPolicyId : firstPolicyId);
        first.lock();
        try {
            second.lock();
            try {
                action.run();
            } finally {
                second.unlock();
            }
        } finally {
            first.unlock();
        }
    }

    private ReentrantLock lockFor(String policyId) {
        return locks.computeIfAbsent(policyId, id -> new ReentrantLock());
    }
}
