package io.github.ggaleano47.coverage.infrastructure;

import io.github.ggaleano47.coverage.application.PolicyEvent;
import java.util.List;
import java.util.concurrent.atomic.LongAdder;

/**
 * Stands in for RabbitMQ. It only counts what it receives: the incidents in this lab are about
 * what happens in the JVM before a message leaves it, so a real broker would add nothing.
 */
public final class MessageBroker {

    private final LongAdder sent = new LongAdder();

    public void send(List<PolicyEvent> batch) {
        sent.add(batch.size());
    }

    public long sent() {
        return sent.sum();
    }
}
