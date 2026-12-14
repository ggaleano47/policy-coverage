package io.github.ggaleano47.coverage.infrastructure;

import io.github.ggaleano47.coverage.application.PolicyEvent;
import io.github.ggaleano47.coverage.application.PolicyEventPublisher;
import java.util.List;

/**
 * INCIDENT 2 (profile {@code incident-tostring}): an OutOfMemoryError caused by one print line.
 *
 * <p>Someone added this line to see the messages in the console before they go to the broker. It
 * is fine in development, where policies have a handful of coverages. Two things make it
 * dangerous in production:
 * <ul>
 *   <li>{@code System.out} has no level and no switch: the line runs in every environment, and it
 *       always builds the full string with {@code toString()} before writing it.</li>
 *   <li>Every event of a bulk carries the same policy snapshot. In memory the snapshot is shared,
 *       but {@code toString()} prints it once per event. A bulk of 100 claims on a policy with
 *       5,000 coverages becomes a string of tens of megabytes.</li>
 * </ul>
 * See docs/incidents/02-tostring-oom.md.
 */
public final class ConsolePrintingEventPublisher implements PolicyEventPublisher {

    private final MessageBroker broker;

    public ConsolePrintingEventPublisher(MessageBroker broker) {
        this.broker = broker;
    }

    @Override
    public void publish(List<PolicyEvent> batch) {
        System.out.println("Publishing batch: " + batch);
        broker.send(batch);
    }
}
