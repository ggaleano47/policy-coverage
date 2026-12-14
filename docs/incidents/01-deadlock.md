# Incident 1: the service stops responding under load (deadlock)

**Profile:** `incident-deadlock` · **Origin:** a classic concurrency failure, built on purpose · **Fix:** [ADR 0001](../adr/0001-one-lock-per-policy.md)

## Symptom

Under load, throughput drops to zero within a second. Requests do not fail; they hang until the client times out. CPU is close to zero, so the service is not busy: it is waiting.

## The concept

A coverage transfer changes two policies, so it takes two locks. If one transfer goes A to B while another goes B to A, each can take its first lock and then wait forever for the second:

```mermaid
sequenceDiagram
    participant T1 as Thread 1: transfer A → B
    participant A as Lock A
    participant B as Lock B
    participant T2 as Thread 2: transfer B → A
    T1->>A: lock() ✓
    T2->>B: lock() ✓
    T1->>B: lock() … waits for Thread 2
    T2->>A: lock() … waits for Thread 1
    Note over T1,T2: Circular wait: neither thread can ever continue
```

A deadlock needs all four Coffman conditions: mutual exclusion, hold and wait, no preemption and circular wait. Taking the locks in one global order (by policy id) removes the circular wait, so the other three can stay.

## Reproduce

All commands run from the project root.

1. Build and start the service with the incident switched on:

   ```bash
   ./gradlew bootJar
   ```

   ```bash
   java -jar build/libs/policy-coverage.jar --spring.profiles.active=incident-deadlock
   ```

2. In a second terminal, start the load:

   ```bash
   ./gradlew loadTest -Pseconds=20 -PlargeBulks=false
   ```

3. When `ok/s` reaches 0, take two thread dumps about 5 seconds apart:

   ```bash
   jcmd -l
   ```

   ```bash
   mkdir -p dumps && jcmd <pid> Thread.print > dumps/deadlock-1.txt
   ```

   ```bash
   jcmd <pid> Thread.print > dumps/deadlock-2.txt
   ```

4. Optional: open the process in VisualVM and go to the Threads tab.

## Evidence

Measured on an Apple M1 Pro laptop with JDK 21.0.3, with the load generator on the same machine.

The load test stalls after the first second. Requests then time out in batches of 32, one per worker, every 5 seconds (the client timeout):

```
Running 32 workers for 20 s (small policies only)
t=  1s  ok/s=   781  failed=0  timedOut=0
t=  2s  ok/s=     0  failed=0  timedOut=0
t=  6s  ok/s=     0  failed=0  timedOut=32
Done: ok=781 failed=0 timedOut=128
```

The thread dump names the cycle. Below, the JDK frames under the lock and the Spring and Tomcat frames above the controller are cut:

```
Found one Java-level deadlock:
=============================
"http-nio-8080-exec-17":
  waiting for ownable synchronizer 0x0000007001e16918, (a java.util.concurrent.locks.ReentrantLock$NonfairSync),
  which is held by "http-nio-8080-exec-25"

"http-nio-8080-exec-25":
  waiting for ownable synchronizer 0x0000007001e2d210, (a java.util.concurrent.locks.ReentrantLock$NonfairSync),
  which is held by "http-nio-8080-exec-17"

Java stack information for the threads listed above:
"http-nio-8080-exec-17":
	- parking to wait for  <0x0000007001e16918> (a java.util.concurrent.locks.ReentrantLock$NonfairSync)
	at java.util.concurrent.locks.ReentrantLock.lock(java.base@21.0.3/ReentrantLock.java:322)
	at io.github.ggaleano47.coverage.infrastructure.ReentrantPolicyLocks.withLocks(ReentrantPolicyLocks.java:45)
	at io.github.ggaleano47.coverage.application.PolicyService.transferCoverage(PolicyService.java:120)
	at io.github.ggaleano47.coverage.api.PolicyController.transfer(PolicyController.java:48)
"http-nio-8080-exec-25":
	- parking to wait for  <0x0000007001e2d210> (a java.util.concurrent.locks.ReentrantLock$NonfairSync)
	at java.util.concurrent.locks.ReentrantLock.lock(java.base@21.0.3/ReentrantLock.java:322)
	at io.github.ggaleano47.coverage.infrastructure.ReentrantPolicyLocks.withLocks(ReentrantPolicyLocks.java:45)
	at io.github.ggaleano47.coverage.application.PolicyService.transferCoverage(PolicyService.java:120)
	at io.github.ggaleano47.coverage.api.PolicyController.transfer(PolicyController.java:48)

Found 1 deadlock.
```

What the dump says:

- The two threads of the cycle are inside a coverage transfer, at line 45 of `ReentrantPolicyLocks`: the `second.lock()` call. Each one holds its first lock and waits for the lock the other one holds.
- The JVM listed four more threads in the same report. They are not part of the cycle; they wait for locks that the cycle holds. One of them only wanted to pay a single claim (`PolicyService.pay`), and it is stuck too: one deadlock freezes every request that touches those policies.
- The second dump, 5 seconds later, shows the same deadlock. Nothing moved, so it is a deadlock, not slow progress.
- In the second dump, 130 threads are `WAITING`. The process used 1.4% CPU.

VisualVM reaches the same verdict without a terminal. Its Threads tab turns red and reports "Deadlock detected!". The Tomcat worker threads are orange, the color VisualVM uses for parked threads, and none of them uses any CPU:

![VisualVM Threads tab: "Deadlock detected!", with the Tomcat worker threads parked and using 0 ms of CPU](../images/01-deadlock-visualvm-threads.png)

## Root cause

`ReentrantPolicyLocks` in this profile takes the two locks in argument order. A transfer A to B locks A then B; a transfer B to A locks B then A. Under load, both happen at once.

## Fix

Lock in a global order: the smaller policy id first, whatever the direction of the transfer. That is the default profile. The fix is one line of logic, so it is guarded by a test.

## Regression test

`PolicyServiceTest.oppositeTransfersFinishAndKeepTheTotal` runs 5,000 transfers A to B and 5,000 B to A at the same time. They must finish within 10 seconds and keep the total limit. The test uses daemon threads: if the deadlock ever comes back, the test fails instead of hanging the build.

## Before and after

32 workers; the deadlock run lasted 20 seconds and the default run 30 seconds:

| | Deadlock profile | Default profile |
|---|---|---|
| Requests served | 781, all in the first second | About 31,000 per second once warmed up |
| Timeouts | 128 | 0 |
