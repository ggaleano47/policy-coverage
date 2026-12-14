package io.github.ggaleano47.coverage.infrastructure;

import io.github.ggaleano47.coverage.application.ProcessedClaims;
import io.github.ggaleano47.coverage.domain.Claim;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * INCIDENT 3 (profile {@code incident-leak}): a slow memory leak.
 *
 * <p>It keeps every claim ever paid, whole objects and not only their keys, and never forgets
 * any. Each claim id is unique, so the map only grows. Under steady load the heap fills until
 * the JVM spends almost all its time collecting garbage. See docs/incidents/03-memory-leak.md.
 */
public final class UnboundedProcessedClaims implements ProcessedClaims {

    private final Map<String, Claim> seen = new ConcurrentHashMap<>();

    @Override
    public boolean contains(Claim claim) {
        return seen.containsKey(ProcessedClaims.keyOf(claim));
    }

    @Override
    public void remember(Claim claim) {
        seen.put(ProcessedClaims.keyOf(claim), claim);
    }
}
