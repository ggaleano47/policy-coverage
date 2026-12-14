package io.github.ggaleano47.coverage.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.ggaleano47.coverage.application.PolicyEvent.ClaimPaid;
import io.github.ggaleano47.coverage.domain.Claim;
import io.github.ggaleano47.coverage.domain.Coverage;
import io.github.ggaleano47.coverage.domain.CoverageTerms;
import io.github.ggaleano47.coverage.domain.InsufficientCoverageException;
import io.github.ggaleano47.coverage.infrastructure.BoundedProcessedClaims;
import io.github.ggaleano47.coverage.infrastructure.ReentrantPolicyLocks;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PolicyServiceTest {

    private final List<List<PolicyEvent>> published = new CopyOnWriteArrayList<>();
    private final PolicyService service = new PolicyService(
            new ReentrantPolicyLocks(true), new BoundedProcessedClaims(100_000), published::add);

    @Test
    void aDuplicateClaimIsPaidOnce() {
        issue("P1", "1000");

        assertEquals(ClaimResult.APPLIED, service.pay(claim("c1", "P1", "10")));
        assertEquals(ClaimResult.DUPLICATE, service.pay(claim("c1", "P1", "10")));

        assertEquals(new BigDecimal("10.00"), autoBi("P1").paid());
    }

    @Test
    void aRejectedClaimIsNotRememberedAndCanBeRetried() {
        issue("P1", "100");
        issue("P2", "1000");
        Claim big = claim("c1", "P1", "150");
        assertThrows(InsufficientCoverageException.class, () -> service.pay(big));

        service.transferCoverage("P2", "P1", "AUTO-BI", new BigDecimal("100"));

        assertEquals(ClaimResult.APPLIED, service.pay(big));
    }

    /** Race condition guard: without the policy lock, concurrent claims can pay above the limit. */
    @Test
    void concurrentClaimsNeverPayAboveTheLimit() throws Exception {
        issue("P1", "1000");
        AtomicInteger applied = new AtomicInteger();
        List<Callable<Void>> tasks = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            int thread = t;
            tasks.add(() -> {
                for (int i = 0; i < 500; i++) {
                    try {
                        service.pay(claim("c-" + thread + "-" + i, "P1", "1"));
                        applied.incrementAndGet();
                    } catch (InsufficientCoverageException expected) {
                        // The limit is reached: later claims must be rejected.
                    }
                }
                return null;
            });
        }

        runAllAtOnce(tasks);

        assertEquals(1000, applied.get());
        assertEquals(new BigDecimal("1000.00"), autoBi("P1").paid());
    }

    /** Deadlock guard: A to B and B to A at the same time must finish, and no limit is lost. */
    @Test
    void oppositeTransfersFinishAndKeepTheTotal() throws Exception {
        issue("P1", "100000");
        issue("P2", "100000");
        Callable<Void> oneToTwo = () -> transfers("P1", "P2", 5_000);
        Callable<Void> twoToOne = () -> transfers("P2", "P1", 5_000);

        runAllAtOnce(List.of(oneToTwo, twoToOne));

        assertEquals(new BigDecimal("200000.00"), autoBi("P1").limit().add(autoBi("P2").limit()));
    }

    @Test
    void aBulkReportsEachClaimAndPublishesOneBatchSharingOneSnapshot() {
        issue("P1", "100");
        service.pay(claim("c0", "P1", "1"));
        published.clear();
        List<Claim> bulk = List.of(
                claim("c0", "P1", "1"),
                claim("c1", "P1", "60"),
                claim("c2", "P1", "60"),
                claim("c3", "P1", "30"));

        BulkClaimSummary summary = service.payBulk("P1", bulk);

        assertEquals(new BulkClaimSummary(2, 1, 1), summary);
        assertEquals(1, published.size());
        List<PolicyEvent> batch = published.getFirst();
        assertEquals(2, batch.size());
        assertSame(((ClaimPaid) batch.get(0)).policy(), ((ClaimPaid) batch.get(1)).policy());
    }

    @Test
    void aBulkCannotCarryClaimsOfAnotherPolicy() {
        issue("P1", "100");

        assertThrows(IllegalArgumentException.class,
                () -> service.payBulk("P1", List.of(claim("c1", "P2", "1"))));
    }

    @Test
    void anUnknownPolicyIsNotFound() {
        assertThrows(PolicyNotFoundException.class, () -> service.coverages("missing"));
    }

    /**
     * Starts every task at the same instant and fails if any takes longer than 10 seconds.
     * Daemon threads: if a deadlock ever comes back, the test fails instead of hanging the build.
     */
    private static void runAllAtOnce(List<Callable<Void>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size(), runnable -> {
            Thread thread = new Thread(runnable);
            thread.setDaemon(true);
            return thread;
        });
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>();
        for (Callable<Void> task : tasks) {
            futures.add(pool.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        try {
            for (Future<Void> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private Void transfers(String from, String to, int count) {
        for (int i = 0; i < count; i++) {
            service.transferCoverage(from, to, "AUTO-BI", BigDecimal.ONE);
        }
        return null;
    }

    private void issue(String policyId, String limit) {
        service.issue(policyId, List.of(new CoverageTerms("AUTO", "AUTO-BI", new BigDecimal(limit))));
    }

    private Coverage autoBi(String policyId) {
        return service.coverages(policyId).getFirst();
    }

    private static Claim claim(String claimId, String policyId, String amount) {
        return new Claim(claimId, policyId, "AUTO-BI", new BigDecimal(amount));
    }
}
