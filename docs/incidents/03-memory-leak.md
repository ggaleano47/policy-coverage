# Incident 3: throughput collapses as the heap fills (slow memory leak)

**Profile:** `incident-leak` · **Origin:** a classic retention leak, built on purpose · **Fix:** [ADR 0002](../adr/0002-in-memory-state-and-bounded-idempotency.md)

## Symptom

The service starts fast. After about half a minute under steady load, responses slow down until the service serves a few hundred requests per second, then a few dozen. No request fails, there is no `OutOfMemoryError`, and the process stays up. Health checks would pass.

## The concept

Incident 2 was a **spike**: huge temporary objects that the heap cannot hold at once. This one is **retention**: small objects that stay reachable forever, so the garbage collector is not allowed to free them.

The idempotency store keeps every claim ever paid, whole objects, in a map that never forgets:

```mermaid
flowchart LR
    R["GC root<br/>(Spring bean)"] --> S[UnboundedProcessedClaims] --> M[ConcurrentHashMap]
    M --> N1["Node → Claim 1"]
    M --> N2["Node → Claim 2"]
    M --> N3["Node → Claim ... N"]
```

Everything reachable from a GC root is alive. Each claim id is unique, so the map grows with every request.

| | Spike (incident 2) | Retention leak (this incident) |
|---|---|---|
| What fills the heap | A few huge, short-lived objects | Many small objects that never die |
| How fast | Seconds | Minutes, depending on traffic |
| Typical ending | `OutOfMemoryError` | A "zombie": alive but almost always collecting garbage |
| Where the dump points | A thread building a giant object | The collection that keeps growing |

## Reproduce

All commands run from the project root. A small heap (256 MB) makes the leak show in under a minute.

1. Build and start the service with the incident switched on and a GC log:

   ```bash
   ./gradlew bootJar
   ```

   ```bash
   mkdir -p dumps && java -Xmx256m -Xlog:gc:file=dumps/gc.log -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=dumps/ -XX:+ExitOnOutOfMemoryError -jar build/libs/policy-coverage.jar --spring.profiles.active=incident-leak
   ```

2. In a second terminal, start steady load of single claims:

   ```bash
   ./gradlew loadTest -Pseconds=180 -PlargeBulks=false
   ```

3. Watch the full collections pile up. The number after the arrow is the heap left after each one:

   ```bash
   grep "Pause Full" dumps/gc.log | tail
   ```

   Or open the process in VisualVM and watch the Monitor tab.

4. Compare two class histograms taken a few seconds apart, in the first 30 seconds. The classes whose count keeps growing point at the leak. Each histogram forces a full collection first, so it counts only live objects:

   ```bash
   jcmd -l
   ```

   ```bash
   jcmd <pid> GC.class_histogram | head -10
   ```

5. To compare collectors, repeat with `-XX:+UseParallelGC` added to step 1.

## Evidence

Measured on an Apple M1 Pro laptop with JDK 21.0.3, a 256 MB heap and the load generator on the same machine, for 180 seconds.

Two class histograms taken 6 seconds apart:

```
 num     #instances         #bytes  class name (module)
-------------------------------------------------------
   1:       1852303       77052112  [B (java.base@21.0.3)
   2:       1849658       44391792  java.lang.String (java.base@21.0.3)
   3:        450575       18023000  java.math.BigDecimal (java.base@21.0.3)
   4:        478002       15296064  java.util.concurrent.ConcurrentHashMap$Node (java.base@21.0.3)
   5:        445523       14256736  io.github.ggaleano47.coverage.domain.Claim
```

```
 num     #instances         #bytes  class name (module)
-------------------------------------------------------
   1:       2331387       96295248  [B (java.base@21.0.3)
   2:       2328732       55889568  java.lang.String (java.base@21.0.3)
   3:        570339       22813560  java.math.BigDecimal (java.base@21.0.3)
   4:        597749       19127968  java.util.concurrent.ConcurrentHashMap$Node (java.base@21.0.3)
   5:        565287       18089184  io.github.ggaleano47.coverage.domain.Claim
```

The growth has a fixed shape. For every new live `Claim` (+119,764) there is one more `BigDecimal` (+119,764), one more map node (+119,747) and four more strings (+479,074), each with its byte array. Four strings per claim: the claim id, the policy id, the coverage code and the map key. A claim that is paid and then forgotten would leave none of them alive, so something keeps every claim and its key.

The GC log shows when the heap ran out of room. The first full collection came 34 seconds after start, and each one freed less than the one before:

```
[34.413s][info][gc] GC(495) Pause Full (G1 Compaction Pause) 251M->236M(256M) 56.653ms
[34.983s][info][gc] GC(528) Pause Full (G1 Compaction Pause) 251M->240M(256M) 53.757ms
...
[184.220s][info][gc] GC(6486) Pause Full (G1 Compaction Pause) 255M->254M(256M) 59.790ms
```

The load test shows the same moment from the client side:

```
t= 10s  ok/s= 31481  failed=0  timedOut=0
t= 30s  ok/s= 28998  failed=0  timedOut=0
t= 40s  ok/s=  1571  failed=0  timedOut=0
t= 60s  ok/s=   273  failed=0  timedOut=0
t= 90s  ok/s=   136  failed=0  timedOut=0
t=179s  ok/s=    38  failed=0  timedOut=0
Done: ok=963686 failed=0 timedOut=0
```

VisualVM shows the same pattern live. This capture is from a separate run with the same settings, at 1 minute 33 seconds of uptime. The used heap climbs to the 256 MB limit and stays there, while CPU use stays high even though throughput has collapsed:

![VisualVM Monitor tab: used heap pinned at the 256 MB limit while CPU use stays high](../images/03-leak-visualvm-monitor.png)

The "GC activity" line reads about 12%, not 98%. VisualVM divides GC time by the number of cores, and this machine has 10. So 12% is more than one full core's worth of time: the collector is busy almost all the time, as the GC log shows.

## Why there is no OutOfMemoryError

The service ran the full 180 seconds on both collectors without one:

| Time in GC pauses, by 30-second window | 0–30 s | 30–60 s | 60–90 s | 90–120 s | 120–150 s | 150–180 s |
|---|---|---|---|---|---|---|
| G1 (default) | 2.2% | 78.6% | 97.7% | 98.3% | 98.0% | 98.6% |
| Parallel GC | 9.4% | 91.4% | 99.5% | 99.6% | 99.6% | 99.5% |

Three things keep the JVM alive:

1. Each request also creates short-lived garbage, so every full collection frees a little room.
2. The leak slows itself down. A service that spends 98% of its time in GC serves a hundred requests per second instead of 30,000, so it retains new claims far more slowly.
3. The JVM's "GC overhead limit" (`OutOfMemoryError: GC overhead limit exceeded`) only exists in the Parallel collector, and it only fires when more than 98% of the time goes to GC **and** less than 2% of the heap is recovered. Here the last Parallel collections still recovered about 8% (`213M->213M(233M)`), so it never fired. In another run of the same kind of leak, with a heavier object per entry, Parallel GC did crash after about 70 seconds. It depends on the workload, so it cannot be relied on.

The lesson: a slow leak usually shows up as a slow service, not as a crash. That is why production services should alert on time spent in GC and on heap usage after GC, not only on errors and restarts.

## Root cause

`UnboundedProcessedClaims` keeps every claim, whole objects and not only keys, and never removes any.

## Fix

`BoundedProcessedClaims`, the default profile: it remembers only the most recent 100,000 keys and drops the oldest. See [ADR 0002](../adr/0002-in-memory-state-and-bounded-idempotency.md).

## Regression test

`BoundedProcessedClaimsTest.forgetsTheOldestClaimOnceTheWindowIsFull` checks that the window never holds more than its capacity.

## Before and after

256 MB heap, 32 workers:

| | `incident-leak` (G1, 180 s) | Default profile (60 s) |
|---|---|---|
| Throughput | About 31,000 req/s, then 136 at 90 s and 38 at 179 s | About 30,000 req/s, steady |
| Time in GC pauses | About 98% from 60 s on | 4.1% |
| Full GCs | About 2,400 | 0 |
| Failed requests | 0 | 0 |

The default run also sent the bulks on the large policy, a heavier mix than the single claims of the leak run.
