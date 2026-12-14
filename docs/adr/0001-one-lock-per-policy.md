# ADR 0001: One lock per policy

**Status:** accepted

## Context

Tomcat serves many requests at the same time, so claims and coverage transfers for the same policy arrive on different threads. Paying a claim is read-modify-write: read what is available, check it, store the new amount. Two claims of 100 can both read "150 available" and both pay, so the coverage pays out more than its limit.

Different policies have nothing in common, so they should not wait for each other.

## Options

1. **One global lock** (a `synchronized` service). Correct and simple, but every policy waits for every other: one change at a time for the whole service.
2. **Optimistic locking** (a version number and retry on conflict). The natural choice with a database. When one policy is busy, for example during a bulk claims file, many requests retry and waste work.
3. **One lock per policy.** Policies change in parallel; operations on the same policy take turns. An operation that touches two policies takes two locks, and that can deadlock.
4. **One writer thread per partition** (`hash(policyId) % N`, as Kafka does with partitions). No locks and a guaranteed order, but a transfer spans two partitions and needs coordination between them.

## Decision

Option 3: a `ReentrantLock` per policy, created on demand in a `ConcurrentHashMap`. A coverage transfer takes both locks in the same global order, by policy id, which removes the circular wait that a deadlock needs.

The domain classes have no locks. `PolicyService` holds the lock around every read and write, so the concurrency policy lives in one place. Events are published after the lock is released, so no request waits on I/O done by another one.

## Consequences

- Reads take the lock too. `Policy` uses a `LinkedHashMap`, and reading one while another thread writes it can return broken data.
- There is one lock object per policy ever seen. The number of policies is bounded by the business, so that is fine.
- A very busy policy (a large commercial policy receiving a claims file) makes its lock the bottleneck. Option 4 is the next step, after measuring that contention.
- [Incident 1](../incidents/01-deadlock.md) shows what happens without the lock order.
