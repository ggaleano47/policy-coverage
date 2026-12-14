package io.github.ggaleano47.coverage.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PolicyTest {

    private final Policy policy = new Policy("P1", List.of(
            new CoverageTerms("AUTO", "AUTO-BI", new BigDecimal("1000.00")),
            new CoverageTerms("HOME", "HOME-FIRE", new BigDecimal("500"))));

    @Test
    void aClaimReducesWhatIsAvailable() {
        policy.pay("AUTO-BI", new BigDecimal("250.50"));

        assertEquals(new BigDecimal("749.50"), coverage("AUTO-BI").available());
        assertEquals(new BigDecimal("250.50"), coverage("AUTO-BI").paid());
    }

    @Test
    void aClaimAboveWhatIsAvailableIsRejectedAndChangesNothing() {
        policy.pay("HOME-FIRE", new BigDecimal("400"));

        assertThrows(InsufficientCoverageException.class, () -> policy.pay("HOME-FIRE", new BigDecimal("100.01")));
        assertEquals(new BigDecimal("100.00"), coverage("HOME-FIRE").available());
    }

    @Test
    void anUnknownCoverageIsNotFound() {
        assertThrows(CoverageNotFoundException.class, () -> policy.pay("LIFE", BigDecimal.ONE));
    }

    @Test
    void moneyNeverHasMoreThanTwoDecimals() {
        assertThrows(IllegalArgumentException.class, () -> new Claim("c1", "P1", "AUTO-BI", new BigDecimal("1.001")));
        assertThrows(IllegalArgumentException.class, () -> new Claim("c1", "P1", "AUTO-BI", new BigDecimal("-1")));
    }

    @Test
    void duplicateCoverageCodesAreRejected() {
        List<CoverageTerms> terms = List.of(
                new CoverageTerms("AUTO", "AUTO-BI", BigDecimal.TEN),
                new CoverageTerms("AUTO", "AUTO-BI", BigDecimal.ONE));

        assertThrows(IllegalArgumentException.class, () -> new Policy("P2", terms));
    }

    @Test
    void limitMovesBetweenPoliciesAndCreatesTheCoverageIfMissing() {
        Policy other = new Policy("P2", List.of(new CoverageTerms("HOME", "HOME-FIRE", BigDecimal.TEN)));

        String product = policy.releaseLimit("AUTO-BI", new BigDecimal("300"));
        other.receiveLimit("AUTO-BI", product, new BigDecimal("300"));

        assertEquals(new BigDecimal("700.00"), coverage("AUTO-BI").limit());
        assertEquals(new BigDecimal("300.00"), other.snapshot().coverages().get(1).limit());
        assertEquals("AUTO", other.snapshot().coverages().get(1).product());
    }

    private Coverage coverage(String code) {
        return policy.snapshot().coverages().stream().filter(c -> c.code().equals(code)).findFirst().orElseThrow();
    }
}
