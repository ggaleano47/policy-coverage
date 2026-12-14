# ADR 0002: In-memory state and a bounded idempotency window

**Status:** accepted

## Context

This project is about correctness under concurrency and JVM diagnosis, not persistence. Partners and upstream systems retry, so the same claim can arrive more than once, and paying it twice means paying real money twice. The service must recognise a claim it already paid.

Remembering every claim forever would make memory grow without limit ([Incident 3](../incidents/03-memory-leak.md)).

## Decision

- Policies live in memory, in a `ConcurrentHashMap`.
- The service remembers the most recent 100,000 (policy, claim id) pairs (`coverage.idempotency.window-size`), and drops the oldest when the window is full.
- It stores only the key, never the whole claim.
- A claim is remembered only after it is paid. A rejected claim (above the available coverage) can be sent again later, for example after the coverage is increased.

## Consequences

- Memory stays flat however many claims arrive.
- A duplicate older than the window would be paid again. Acceptable for this lab, not for production.
- State is lost on restart.

## In production

- Policies and claims in a database. The idempotency check becomes a unique constraint on `(policy_id, claim_id)`, written in the same transaction as the coverage update.
- Claims read from a durable queue or log, partitioned by policy id, which also gives the per-policy order of ADR 0001's option 4.
