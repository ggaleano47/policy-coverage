package io.github.ggaleano47.coverage.loadtest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;

/**
 * Sends a production-like mix to a running service and prints throughput every second:
 * <ul>
 *   <li>65%: one claim on one of five small policies (3 coverages each).</li>
 *   <li>30%: a coverage transfer between two of those small policies. Opposite transfers at the
 *       same time are what expose the deadlock.</li>
 *   <li>5%: a bulk of 100 claims on one large policy with 5,000 coverages, like a claims file
 *       from a partner. This is what exposes the {@code toString()} incident.</li>
 * </ul>
 * Every claim id is unique, which is what makes the slow leak grow.
 *
 * <p>Arguments: base URL, seconds, concurrent workers, and whether to send the large-policy bulks
 * ({@code false} gives development-like traffic: small policies only). Run it with
 * {@code ./gradlew loadTest}.
 */
public final class LoadGenerator {

    private static final List<String> SMALL_POLICIES = List.of("P1", "P2", "P3", "P4", "P5");
    private static final String LARGE_POLICY = "L1";
    private static final int LARGE_POLICY_COVERAGES = 5_000;
    private static final int BULK_SIZE = 100;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    private final String baseUrl;
    private final boolean largeBulks;
    private final LongAdder ok = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder timedOut = new LongAdder();

    private LoadGenerator(String baseUrl, boolean largeBulks) {
        this.baseUrl = baseUrl;
        this.largeBulks = largeBulks;
    }

    public static void main(String[] args) throws Exception {
        String baseUrl = args.length > 0 ? args[0] : "http://localhost:8080";
        int seconds = args.length > 1 ? Integer.parseInt(args[1]) : 60;
        int workers = args.length > 2 ? Integer.parseInt(args[2]) : 32;
        boolean largeBulks = args.length <= 3 || Boolean.parseBoolean(args[3]);
        new LoadGenerator(baseUrl, largeBulks).run(seconds, workers);
    }

    private void run(int seconds, int workers) throws InterruptedException {
        System.out.printf("Issuing %d small policies and 1 policy with %d coverages at %s%n",
                SMALL_POLICIES.size(), LARGE_POLICY_COVERAGES, baseUrl);
        for (String policy : SMALL_POLICIES) {
            send(smallPolicy(policy));
        }
        send(largePolicy());
        if (ok.sum() < SMALL_POLICIES.size() + 1) {
            System.out.printf("Seeding failed. Is the service running at %s, freshly started?%n", baseUrl);
            return;
        }
        ok.reset();

        System.out.printf("Running %d workers for %d s%s%n", workers, seconds,
                largeBulks ? "" : " (small policies only)");
        Instant end = Instant.now().plusSeconds(seconds);
        // Virtual threads: each worker spends almost all its time waiting for HTTP responses.
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < workers; i++) {
                pool.submit(() -> work(end));
            }
            report(end);
        }
        System.out.printf("Done: ok=%d failed=%d timedOut=%d%n", ok.sum(), failed.sum(), timedOut.sum());
    }

    private void work(Instant end) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        while (Instant.now().isBefore(end)) {
            int dice = random.nextInt(100);
            if (dice < 65) {
                send(claim(SMALL_POLICIES.get(random.nextInt(SMALL_POLICIES.size()))));
            } else if (dice < 95) {
                int from = random.nextInt(SMALL_POLICIES.size());
                int to = (from + 1 + random.nextInt(SMALL_POLICIES.size() - 1)) % SMALL_POLICIES.size();
                send(transfer(SMALL_POLICIES.get(from), SMALL_POLICIES.get(to)));
            } else if (largeBulks) {
                send(bulkOnLargePolicy(random));
            } else {
                send(claim(SMALL_POLICIES.get(random.nextInt(SMALL_POLICIES.size()))));
            }
        }
    }

    private void report(Instant end) throws InterruptedException {
        long start = System.nanoTime();
        long previousOk = 0;
        while (Instant.now().isBefore(end)) {
            Thread.sleep(1_000);
            long currentOk = ok.sum();
            System.out.printf("t=%3ds  ok/s=%6d  failed=%d  timedOut=%d%n",
                    (System.nanoTime() - start) / 1_000_000_000, currentOk - previousOk, failed.sum(), timedOut.sum());
            previousOk = currentOk;
        }
    }

    private void send(HttpRequest request) {
        try {
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() < 300) {
                ok.increment();
            } else {
                failed.increment();
            }
        } catch (HttpTimeoutException e) {
            timedOut.increment();
        } catch (IOException e) {
            failed.increment();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private HttpRequest smallPolicy(String policyId) {
        return post("/policies", """
                {"policyId": "%s", "coverages": [
                  {"product": "AUTO", "code": "AUTO-BI", "limit": 1000000.00},
                  {"product": "AUTO", "code": "AUTO-PD", "limit": 500000.00},
                  {"product": "HOME", "code": "HOME-FIRE", "limit": 800000.00}
                ]}""".formatted(policyId));
    }

    /** 50 products with 100 coverages each: a large commercial policy. */
    private HttpRequest largePolicy() {
        StringJoiner coverages = new StringJoiner(",");
        for (int i = 0; i < LARGE_POLICY_COVERAGES; i++) {
            coverages.add("""
                    {"product": "PROD-%02d", "code": "%s", "limit": 1000000.00}""".formatted(i / 100, largeCode(i)));
        }
        return post("/policies", """
                {"policyId": "%s", "coverages": [%s]}""".formatted(LARGE_POLICY, coverages));
    }

    private HttpRequest claim(String policyId) {
        return post("/claims", """
                {"claimId": "%s", "policyId": "%s", "coverageCode": "AUTO-BI", "amount": 1.00}"""
                .formatted(UUID.randomUUID(), policyId));
    }

    private HttpRequest bulkOnLargePolicy(ThreadLocalRandom random) {
        StringJoiner claims = new StringJoiner(",");
        for (int i = 0; i < BULK_SIZE; i++) {
            claims.add("""
                    {"claimId": "%s", "coverageCode": "%s", "amount": 1.00}"""
                    .formatted(UUID.randomUUID(), largeCode(random.nextInt(LARGE_POLICY_COVERAGES))));
        }
        return post("/policies/" + LARGE_POLICY + "/claims/bulk", """
                {"claims": [%s]}""".formatted(claims));
    }

    private HttpRequest transfer(String from, String to) {
        return post("/coverage-transfers", """
                {"fromPolicyId": "%s", "toPolicyId": "%s", "coverageCode": "AUTO-BI", "amount": 1.00}"""
                .formatted(from, to));
    }

    private static String largeCode(int index) {
        return "PROD-%02d-COV-%03d".formatted(index / 100, index % 100);
    }

    private HttpRequest post(String path, String json) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
    }
}
