package io.github.ggaleano47.coverage.application;

import java.util.List;

/** Port: sends a batch of events to the message broker (RabbitMQ in production). */
public interface PolicyEventPublisher {

    void publish(List<PolicyEvent> batch);
}
