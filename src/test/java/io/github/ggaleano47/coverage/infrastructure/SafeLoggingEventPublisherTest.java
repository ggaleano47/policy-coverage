package io.github.ggaleano47.coverage.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.ggaleano47.coverage.application.PolicyEvent;
import io.github.ggaleano47.coverage.application.PolicyEvent.ClaimPaid;
import io.github.ggaleano47.coverage.domain.Coverage;
import io.github.ggaleano47.coverage.domain.PolicySnapshot;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/** Regression test for incident 2: logging a batch must not cost more for a bigger policy. */
class SafeLoggingEventPublisherTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(SafeLoggingEventPublisher.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Level previousLevel;

    @BeforeEach
    void captureDebugLogs() {
        previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void restoreLogger() {
        logger.detachAppender(appender);
        logger.setLevel(previousLevel);
    }

    @Test
    void theLogLineStaysSmallForABulkOnAHugePolicy() {
        MessageBroker broker = new MessageBroker();
        List<Coverage> coverages = IntStream.range(0, 5_000)
                .mapToObj(i -> new Coverage("PROD-" + i / 100, "COV-" + i, new BigDecimal("1000.00"), BigDecimal.ZERO))
                .toList();
        PolicySnapshot hugePolicy = new PolicySnapshot("L1", coverages);
        List<PolicyEvent> batch = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            batch.add(new ClaimPaid("c" + i, "L1", "COV-1", BigDecimal.ONE, hugePolicy));
        }

        new SafeLoggingEventPublisher(broker).publish(batch);

        assertEquals(100, broker.sent());
        String line = appender.list.getFirst().getFormattedMessage();
        assertTrue(line.length() < 200, "log line has " + line.length() + " characters");
    }
}
