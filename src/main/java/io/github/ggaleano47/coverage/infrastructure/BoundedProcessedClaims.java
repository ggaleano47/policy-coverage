package io.github.ggaleano47.coverage.infrastructure;

import io.github.ggaleano47.coverage.application.ProcessedClaims;
import io.github.ggaleano47.coverage.domain.Claim;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers only the most recent {@code capacity} claim keys, so memory stays flat however many
 * claims arrive. The trade-off: a duplicate older than the window is paid again.
 * See docs/adr/0002-in-memory-state-and-bounded-idempotency.md.
 */
public final class BoundedProcessedClaims implements ProcessedClaims {

    private final Map<String, Boolean> recent;

    public BoundedProcessedClaims(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        // Insertion order + removeEldestEntry = drop the oldest key once the window is full.
        this.recent = new LinkedHashMap<String, Boolean>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                return size() > capacity;
            }
        };
    }

    // synchronized: callers of different policies share this one map. Both operations are
    // O(1), so the critical section is short.
    @Override
    public synchronized boolean contains(Claim claim) {
        return recent.containsKey(ProcessedClaims.keyOf(claim));
    }

    @Override
    public synchronized void remember(Claim claim) {
        recent.put(ProcessedClaims.keyOf(claim), Boolean.TRUE);
    }
}
