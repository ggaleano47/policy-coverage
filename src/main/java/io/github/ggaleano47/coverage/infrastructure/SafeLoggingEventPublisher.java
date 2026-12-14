package io.github.ggaleano47.coverage.infrastructure;

import io.github.ggaleano47.coverage.application.PolicyEvent;
import io.github.ggaleano47.coverage.application.PolicyEventPublisher;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Logs what a batch is, never what it holds: event count, policy and the size of the payload.
 * The cost of the log line is the same for a policy with 3 coverages or with 5,000.
 * See docs/incidents/02-tostring-oom.md.
 */
public final class SafeLoggingEventPublisher implements PolicyEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(SafeLoggingEventPublisher.class);

    private final MessageBroker broker;

    public SafeLoggingEventPublisher(MessageBroker broker) {
        this.broker = broker;
    }

    @Override
    public void publish(List<PolicyEvent> batch) {
        // Parameterized logging: the arguments are only formatted if DEBUG is on, and they are small.
        log.debug("Publishing {} events for policy {}", batch.size(), batch.getFirst().policyId());
        broker.send(batch);
    }
}
