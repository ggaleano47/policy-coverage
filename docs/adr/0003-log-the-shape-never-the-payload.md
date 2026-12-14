# ADR 0003: Log the shape of a message, never its payload

**Status:** accepted

## Context

Every policy event carries the policy state after the change. A policy can have 3 coverages or 5,000, and a bulk of claims produces one event per claim, all sharing the same snapshot. In memory that sharing is cheap. In text it is not: `toString()` prints the snapshot once per event.

Printing or logging a whole batch therefore costs memory in proportion to events × coverages. [Incident 2](../incidents/02-tostring-oom.md) shows one such line taking the service down.

## Decision

- Log identifiers and sizes: event count, policy id. Never `toString()` of a payload, an event or a collection of them.
- No `System.out` or `System.err` in service code. It has no level and no switch, so it runs, and builds its string, in every environment.
- Use parameterized logging (`log.debug("... {}", value)`), never string concatenation. Concatenation runs before the logger checks the level, so the cost is paid even with DEBUG off.
- Guard the rule with a test: `SafeLoggingEventPublisherTest` publishes a bulk on a 5,000-coverage policy and checks that the log line stays under 200 characters.

## Consequences

- A log line costs the same for any policy size.
- To inspect a payload, use the broker's own tooling or a size-limited dump, not the application log.
- In production, add alerts on heap usage after GC and on time spent in GC, so the next unexpected allocation is seen before it becomes an outage.
