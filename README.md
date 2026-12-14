# Policy Coverage

A Java 21 and Spring Boot service that pays insurance claims and keeps every policy's coverage correct under heavy concurrent load. It is also a hands-on lab for diagnosing JVM failures with standard tools.

**Stack:** Java 21 · Spring Boot 4 · Gradle · JUnit 5 · `jcmd` · VisualVM

## Why this project

The scenario comes from my own production experience. On a high-volume insurance platform, one of our microservices crashed with `OutOfMemoryError` under load. I reproduced it locally, followed the heap dump and the GC logs to huge byte arrays, and found a `System.out.println`, added to see the messages in the console, that printed entire event batches through `toString()` as one giant string. It was harmless in development and fatal with a policy that had very many products and coverages.

This project rebuilds that failure, and two other classic ways a JVM service fails, inside a realistic service, so each one can be reproduced, measured and fixed in the open.

**The goal** is to answer four questions about the service with evidence, not assumptions: what it does, why it is designed this way, how it fails, and how you know. I went deep on one hard problem, keeping coverage correct under concurrent writes, instead of spreading the effort across many features.

## Highlights

- **About 30,000 requests per second on a laptop, with zero failed requests.** 32 concurrent clients send claims, coverage transfers and bulk claim files, including bulks on a large commercial policy with 5,000 coverages.
- **No overpaid coverage and no deadlocks.** Each policy has its own lock, and a coverage transfer always takes its two locks in the same global order. Concurrency tests guard both properties.
- **Idempotent claims.** A retried claim is paid once and answered with `DUPLICATE`. Money is `BigDecimal` with two decimals, never `double`.
- **Three production-style JVM failures, reproducible on demand.** A deadlock, an `OutOfMemoryError` caused by one `System.out.println`, and a slow memory leak. Each is injected behind a Spring profile and diagnosed end to end with thread dumps, class histograms, GC logs, heap dumps and VisualVM.
- **Clean architecture.** A framework-free domain, ports and adapters, RFC 9457 problem details for errors, and ADRs for the key decisions.

## The three incidents

Each incident swaps a single bean in `CoverageConfiguration` behind a Spring profile. The rest of the service runs the same code, so the measured difference comes from that one change. Each write-up has the full evidence and the steps to reproduce it.

| # | Profile | What breaks | Diagnosed with | Write-up |
|---|---|---|---|---|
| 1 | `incident-deadlock` | Two opposite coverage transfers lock each other; throughput drops to zero | `jcmd Thread.print`, VisualVM | [Deadlock](docs/incidents/01-deadlock.md) |
| 2 | `incident-tostring` | One `System.out.println` renders a bulk on a large policy as a 40 MB string; the JVM dies with `OutOfMemoryError` | GC log, heap dump, VisualVM | [OOM from `toString()`](docs/incidents/02-tostring-oom.md) |
| 3 | `incident-leak` | The idempotency store never forgets; the service becomes a "zombie" that spends 98% of its time in GC | GC log, `jcmd GC.class_histogram`, VisualVM | [Slow memory leak](docs/incidents/03-memory-leak.md) |

### 1. Deadlock: the service stops responding

*A classic concurrency failure, built on purpose.*

- **Symptom:** under load, throughput drops to zero within a second. Requests hang until the client times out. CPU sits at 1.4%: the service is not working, it is waiting.
- **Evidence:** 781 requests in the first second, then none, and 128 timeouts. `jcmd Thread.print` reports `Found one Java-level deadlock` and points at `ReentrantPolicyLocks.java:45`, the `second.lock()` call. A second dump, 5 seconds later, shows the same cycle, so nothing moved. Four more threads were stuck behind the cycle; one of them only wanted to pay a claim.
- **Root cause:** a transfer from A to B and one from B to A take their two locks in argument order. Each holds one lock and waits forever for the other.
- **Fix:** always lock the smaller policy id first, whatever the direction. That breaks the circular wait. See [ADR 0001](docs/adr/0001-one-lock-per-policy.md).
- **Guard:** `oppositeTransfersFinishAndKeepTheTotal` runs 5,000 transfers each way at the same time. They must finish within 10 seconds and keep the total.

![VisualVM Threads tab: "Deadlock detected!", with the Tomcat worker threads parked and using 0 ms of CPU](docs/images/01-deadlock-visualvm-threads.png)

### 2. OutOfMemoryError: one print line takes the service down

*A replica of the production incident described in [Why this project](#why-this-project).*

- **Symptom:** the service works in development. As soon as bulk claims for a large policy (5,000 coverages) arrive, the JVM dies with `OutOfMemoryError: Java heap space` within the first second of load.
- **Evidence:** 229 requests, then the JVM exits. The GC log has 42 humongous allocations and 18 full collections, and the last one frees nothing. In the heap dump the JVM wrote on its own, `byte[]` takes 94.6% of the heap, and 16 request threads sit on the `println` line, still building the string. With small policies only, the same code looks healthy, but it prints 199 MB to the console in 30 seconds.
- **Root cause:** `System.out.println("Publishing batch: " + batch)` builds the whole text before printing anything. The 100 events of a bulk share one policy snapshot in memory, but `toString()` renders it once per event: one line of about 39.5 million characters, about 40 MB, plus the copies the `StringBuilder` makes as it grows.
- **Fix:** no `System.out`. The logger records only the shape of the batch, its event count and policy id, with parameterized logging. See [ADR 0003](docs/adr/0003-log-the-shape-never-the-payload.md).
- **Guard:** `theLogLineStaysSmallForABulkOnAHugePolicy`: with DEBUG on, a bulk of 100 claims on a 5,000-coverage policy must produce a log line under 200 characters.

![VisualVM heap dump summary: the OutOfMemoryError thread, and byte arrays taking 94.6% of the heap](docs/images/02-tostring-heap-dump-summary.png)

### 3. Slow memory leak: alive, but always collecting garbage

*A classic retention leak, built on purpose.*

- **Symptom:** the service starts at about 31,000 requests per second. After about 30 seconds it collapses: 1,571 at 40 seconds, 136 at 90 seconds and 38 at 179 seconds. No request fails, there is no `OutOfMemoryError`, and the process stays up, so health checks would pass.
- **Evidence:** two class histograms taken 6 seconds apart grow with a fixed shape: for every new `Claim` (+119,764), one more `BigDecimal`, one more map node and four more strings. The first full GC comes at 34 seconds, and each one frees less than the one before. From 60 seconds on, about 98% of the time goes to GC pauses, and 99.5% with Parallel GC.
- **Root cause:** the idempotency store keeps every paid claim, whole objects, and never forgets any.
- **Fix:** remember only the most recent 100,000 keys and drop the oldest. See [ADR 0002](docs/adr/0002-in-memory-state-and-bounded-idempotency.md).
- **Guard:** `forgetsTheOldestClaimOnceTheWindowIsFull` checks that the window never grows past its capacity.
- **Lesson:** a slow leak usually shows up as a slow service, not as a crash. Alert on time spent in GC and on heap usage after GC, not only on errors and restarts.

![VisualVM Monitor tab: used heap pinned at the 256 MB limit while CPU use stays high](docs/images/03-leak-visualvm-monitor.png)

Incidents 2 and 3 are the two shapes of memory trouble: a **spike** of huge temporary objects that ends in a crash, and **retention** of small objects that ends in a slow service that never crashes.

### Measured results

Apple M1 Pro, JDK 21.0.3, with the load generator on the same machine.

| Scenario | Throughput | Errors | What the diagnostics show |
|---|---|---|---|
| Default, 256 MB heap, 60 s, with large-policy bulks | About 30,000 req/s (1,710,687 requests) | 0 | 4.1% of the time in GC, no full GC |
| Deadlock profile, 20 s | 781 requests, then 0 | 128 timeouts | `Found one Java-level deadlock` at `ReentrantPolicyLocks.java:45` |
| `toString()` profile, small policies only, 30 s | About 25,000 req/s (754,675 requests) | 0 | Looks healthy, but prints 199 MB to the console in 30 s |
| `toString()` profile, with large-policy bulks | 229 requests, then the JVM exits | Every later request | `OutOfMemoryError: Java heap space`, heap dump written automatically |
| Leak profile, 256 MB heap, 180 s | From about 31,000 to 38 req/s | 0 | About 98% of the time in GC, no `OutOfMemoryError` |

## Quick start

Needs JDK 21.

```bash
./gradlew bootRun
```

```bash
curl -i -X POST localhost:8080/policies -H 'Content-Type: application/json' \
  -d '{"policyId":"P1","coverages":[{"product":"AUTO","code":"AUTO-BI","limit":100000.00}]}'
```

```bash
curl -i -X POST localhost:8080/claims -H 'Content-Type: application/json' \
  -d '{"claimId":"c-1","policyId":"P1","coverageCode":"AUTO-BI","amount":2500.00}'
```

```bash
curl localhost:8080/policies/P1/coverages
```

Run the tests:

```bash
./gradlew test
```

With the service running, run the load test in another terminal. It prints successful requests per second:

```bash
./gradlew loadTest -Pseconds=30 -Pworkers=32
```

Add `-PlargeBulks=false` for development-like traffic: small policies only.

## API

| Endpoint | What it does |
|---|---|
| `POST /policies` | Issues a policy with its products, coverages and limits. `409` if it already exists. |
| `POST /claims` | Pays one claim. `201` when paid, `200` with `DUPLICATE` when that claim id was already paid on that policy, `422` when it exceeds the available coverage. |
| `POST /policies/{id}/claims/bulk` | Pays a claims file for one policy (up to 1,000 claims) and returns how many were applied, duplicates or rejected. |
| `POST /coverage-transfers` | Moves available limit of one coverage from one policy to another, all or nothing. |
| `GET /policies/{id}/coverages` | Limit, paid and available amount per coverage. |

Business rules: a coverage never pays above its available amount, a claim sent twice is paid once, and issuing a policy or paying a claim publishes an event with the policy state for downstream systems.

## Architecture

```
api             HTTP, validation, error mapping (RFC 9457 problem details)
 └─ application PolicyService + the ports it needs: PolicyLocks, ProcessedClaims, PolicyEventPublisher
     └─ domain  Policy, Coverage, Claim, Money: business rules, no framework, no locks
infrastructure  implementations of the ports, the message broker stand-in, and the Spring wiring
```

- **Concurrency:** one `ReentrantLock` per policy, so different policies change in parallel. A transfer takes two locks, always in the same order, which makes a lock cycle impossible. Events are published after the lock is released. See [ADR 0001](docs/adr/0001-one-lock-per-policy.md).
- **State and idempotency:** state lives in memory. To reject duplicates, the service remembers the most recent 100,000 (policy, claim id) pairs. See [ADR 0002](docs/adr/0002-in-memory-state-and-bounded-idempotency.md).
- **Events and logging:** events go to a broker port (RabbitMQ in production, an in-memory stand-in here). Logs describe a batch by its size and ids, never by its payload. See [ADR 0003](docs/adr/0003-log-the-shape-never-the-payload.md).

## Testing

21 tests cover the domain rules, the HTTP contract, the concurrency and the logging. Each incident above lists the test that guards it. The core business rule has its own:

- `concurrentClaimsNeverPayAboveTheLimit`: 8 threads send 4,000 claims of 1.00 against a coverage of 1,000.00. Exactly 1,000 are paid. Without the lock, the coverage pays out more than its limit.

## How I worked

- **AI-assisted, human-owned.** I used Claude Code, an AI coding agent, to generate the implementation, the tests, the load generator and the write-ups. I owned the scenario, the requirements, the design choices and the bar for done: nothing counted as finished until it was built, run and measured on my machine.
- **Evidence over assumptions.** Every number in this repository comes from a real run: the throughput, the thread dumps, the class histograms, the GC logs, the heap dumps and the VisualVM screenshots.
- **The data wins over the plan.** I expected the slow leak to end in `OutOfMemoryError`, at least with the Parallel collector. The measurements said otherwise: on both collectors the service stayed alive, spending 98–99% of its time in GC. The write-up explains why, and why that is the more dangerous outcome in production.
