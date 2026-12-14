package io.github.ggaleano47.coverage.infrastructure;

import io.github.ggaleano47.coverage.application.PolicyEventPublisher;
import io.github.ggaleano47.coverage.application.PolicyLocks;
import io.github.ggaleano47.coverage.application.PolicyService;
import io.github.ggaleano47.coverage.application.ProcessedClaims;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Wires the application. Each incident profile swaps one bean, so every incident is one visible
 * switch and the rest of the code is the same in all runs.
 */
@Configuration
public class CoverageConfiguration {

    @Bean
    @Profile("!incident-deadlock")
    PolicyLocks orderedPolicyLocks() {
        return new ReentrantPolicyLocks(true);
    }

    @Bean
    @Profile("incident-deadlock")
    PolicyLocks unorderedPolicyLocks() {
        return new ReentrantPolicyLocks(false);
    }

    @Bean
    MessageBroker messageBroker() {
        return new MessageBroker();
    }

    @Bean
    @Profile("!incident-tostring")
    PolicyEventPublisher safeLoggingEventPublisher(MessageBroker broker) {
        return new SafeLoggingEventPublisher(broker);
    }

    @Bean
    @Profile("incident-tostring")
    PolicyEventPublisher consolePrintingEventPublisher(MessageBroker broker) {
        return new ConsolePrintingEventPublisher(broker);
    }

    @Bean
    @Profile("!incident-leak")
    ProcessedClaims boundedProcessedClaims(@Value("${coverage.idempotency.window-size}") int windowSize) {
        return new BoundedProcessedClaims(windowSize);
    }

    @Bean
    @Profile("incident-leak")
    ProcessedClaims unboundedProcessedClaims() {
        return new UnboundedProcessedClaims();
    }

    @Bean
    PolicyService policyService(PolicyLocks locks, ProcessedClaims processedClaims, PolicyEventPublisher publisher) {
        return new PolicyService(locks, processedClaims, publisher);
    }
}
