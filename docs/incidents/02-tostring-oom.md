# Incident 2: one print line takes the service down (OutOfMemoryError)

**Profile:** `incident-tostring` · **Origin:** a replica of a production incident I handled on an insurance platform · **Fix:** [ADR 0003](../adr/0003-log-the-shape-never-the-payload.md)

## Symptom

The service works in development and under normal load. In production, as soon as claims for a large commercial policy arrive in bulk, the JVM dies with `OutOfMemoryError: Java heap space` within seconds. Nothing in the business logic changed.

## The concept

Someone added one line to see the messages in the console before they go to the broker:

```java
System.out.println("Publishing batch: " + batch);
```

Two facts turn it into an outage:

1. **The string is built before anything is printed.** Java first evaluates the argument: it calls `batch.toString()` and builds the whole text in memory. Only then does `println` write it. `System.out` has no level and no switch, so this happens in every environment, on every call.
2. **`toString()` multiplies what memory shares.** Each event of a bulk carries the same policy snapshot. In memory, the 100 events point to one snapshot. In text, the snapshot is printed 100 times.

The same trap hides in `log.debug("Publishing batch: " + batch)`: the concatenation runs before the logger checks the level, so the string is built even with DEBUG off.

```mermaid
flowchart LR
    subgraph Heap["In memory: shared"]
        E1[ClaimPaid 1] --> S[(Policy snapshot<br/>5,000 coverages)]
        E2[ClaimPaid 2] --> S
        E3[ClaimPaid ...100] --> S
    end
    Heap -- "batch.toString()" --> T["One String<br/>100 × 5,000 coverages<br/>≈ 39.5 million characters"]
```

Measured with the classes of this project:

| Batch | Length of the printed line |
|---|---|
| 1 claim on a policy with 3 coverages (development) | 370 characters |
| 100 claims on a policy with 5,000 coverages (production) | 39,516,118 characters, about 40 MB |

Building it costs more than 40 MB: the `StringBuilder` doubles its array as it grows, and the final `String` is one more copy. With a few of these requests at the same time, a 256 MB heap cannot hold them.

## Reproduce

All commands run from the project root. The JVM flags are the ones a production service should have: write a heap dump on `OutOfMemoryError`, and exit so the orchestrator restarts the process instead of leaving it half broken.

1. Build and start the service with the incident switched on. The incident prints every batch to standard output, so send the output to a file:

   ```bash
   ./gradlew bootJar
   ```

   ```bash
   mkdir -p dumps && java -Xmx256m -Xlog:gc:file=dumps/gc.log -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=dumps/ -XX:+ExitOnOutOfMemoryError -jar build/libs/policy-coverage.jar --spring.profiles.active=incident-tostring > dumps/server.log 2>&1
   ```

2. First, development-like traffic: small policies only. Nothing breaks, but watch `dumps/server.log` grow:

   ```bash
   ./gradlew loadTest -Pseconds=30 -PlargeBulks=false
   ```

3. Restart the service (step 1), then send production-like traffic, with bulks on the large policy:

   ```bash
   ./gradlew loadTest -Pseconds=60
   ```

   ```bash
   grep -a "OutOfMemoryError" dumps/server.log
   ```

4. Open the heap dump the JVM wrote in `dumps/` with VisualVM or Eclipse MAT.

## Evidence

Measured on an Apple M1 Pro laptop with JDK 21.0.3, a 256 MB heap and the load generator on the same machine.

With development-like traffic, the incident profile looks healthy:

```
Running 32 workers for 30 s (small policies only)
t= 10s  ok/s= 27051  failed=0  timedOut=0
t= 30s  ok/s= 27786  failed=0  timedOut=0
Done: ok=754675 failed=0 timedOut=0
```

No full GC, and about 2% of the time in GC pauses. The cost is in the console: in those 30 seconds the service printed 528,253 batches, 199 MB of text, to standard output. Under the same traffic, the default profile wrote 2.7 KB. In production, that output goes to the log pipeline.

With production-like traffic, the JVM dies about 4.4 seconds after it started, within the first second of load:

```
t=  1s  ok/s=   229  failed=1153  timedOut=0
t=  2s  ok/s=     0  failed=19553  timedOut=0
t=  3s  ok/s=     0  failed=44474  timedOut=0
...
Done: ok=229 failed=1650113 timedOut=0
```

```
java.lang.OutOfMemoryError: Java heap space
Dumping heap to dumps/tostring/java_pid89753.hprof ...
Heap dump file created [269082267 bytes in 0.228 secs]
Terminating due to java.lang.OutOfMemoryError: Java heap space
```

After the process exits, every request fails with a refused connection: that is the `failed` count. Not one of the giant lines reached the console. The largest line printed was the large policy being issued, at 390,093 characters.

The GC log shows the giant strings. In G1, an object larger than half a region (here 512 KB) is a *humongous* object and goes straight to the old generation. The log has 42 humongous-allocation entries and 18 full collections, and the last full collection frees nothing:

```
[4.359s][info][gc] GC(124) Pause Young (Normal) (G1 Humongous Allocation) 251M->250M(256M) 0.422ms
[4.368s][info][gc] GC(125) Pause Full (G1 Compaction Pause) 250M->242M(256M) 9.378ms
[4.387s][info][gc] GC(126) Pause Full (G1 Compaction Pause) 242M->242M(256M) 19.002ms
```

The heap dump that the JVM wrote on its own, opened in VisualVM, names the thread and the culprit:

![VisualVM heap dump summary: the OutOfMemoryError thread, and byte arrays taking 94.6% of the heap](../images/02-tostring-heap-dump-summary.png)

- **Who:** the error was thrown in `http-nio-8080-exec-19`, a request thread.
- **What:** `byte[]` takes 237,712,880 bytes, 94.6% of the heap. Strings in Java 9+ keep their characters in a `byte[]`, so giant byte arrays usually mean giant strings or string builders.
- **Where:** the five largest objects are byte arrays of 24,970,384 bytes each, all the same size. Several arrays of exactly the same size suggest several requests building the same kind of string at once.
- **Which line:** the heap dump also stores the stack of every thread. 16 request threads were inside line 32 of `ConsolePrintingEventPublisher`, the `println` line, still building the string. None of them had reached `PrintStream`: memory ran out while the text was being built, before a single character was printed. One of those stacks, with the JDK method-handle frames cut:

  ```
  at java.lang.StringConcatHelper.newArray(StringConcatHelper.java:511)
  at io.github.ggaleano47.coverage.application.PolicyEvent$ClaimPaid.toString(PolicyEvent.java:17)
  at java.lang.String.valueOf(String.java:4465)
  at java.lang.StringBuilder.append(StringBuilder.java:173)
  at java.util.AbstractCollection.toString(AbstractCollection.java:459)
  at java.lang.String.valueOf(String.java:4465)
  at io.github.ggaleano47.coverage.infrastructure.ConsolePrintingEventPublisher.publish(ConsolePrintingEventPublisher.java:32)
  at io.github.ggaleano47.coverage.application.PolicyService.payBulk(PolicyService.java:107)
  at io.github.ggaleano47.coverage.api.PolicyController.payBulk(PolicyController.java:43)
  ```

- **What is not there:** policies, claims and events take almost nothing. After `byte[]`, no class takes even 1% of the heap. The data is small; its text is huge.

## Root cause

A print line that renders a whole batch with `toString()`. Its cost grows with events × coverages, and `System.out` pays it in every environment. Small policies hide it; one large policy exposes it.

## Fix

`SafeLoggingEventPublisher`, the default profile: no `System.out`, and the logger records only the shape of the batch (event count and policy id) with parameterized logging. The line has the same cost for 3 coverages or 5,000. See [ADR 0003](../adr/0003-log-the-shape-never-the-payload.md).

In production, add two things this lab cannot show: an alert on heap usage after GC, and a team rule to never print or log full payloads.

## Regression test

`SafeLoggingEventPublisherTest` publishes a bulk of 100 claims on a policy with 5,000 coverages, with DEBUG on, and checks that the log line stays under 200 characters.

## Before and after

60 seconds of production-like traffic (with bulks on the large policy), 256 MB heap, same JVM flags:

| | `incident-tostring` | Default profile |
|---|---|---|
| Requests served | 229, then the JVM exits | 1,710,687 (about 30,000 per second) |
| Failed requests | 1,650,113 | 0 |
| Full GCs | 18 in about 4.4 seconds of uptime | 0 |
| Time in GC pauses | Not measurable: the process died | 4.1% |
