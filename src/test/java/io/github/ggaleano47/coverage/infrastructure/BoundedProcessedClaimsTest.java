package io.github.ggaleano47.coverage.infrastructure;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.ggaleano47.coverage.domain.Claim;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class BoundedProcessedClaimsTest {

    @Test
    void forgetsTheOldestClaimOnceTheWindowIsFull() {
        BoundedProcessedClaims processed = new BoundedProcessedClaims(2);
        processed.remember(claim("c1"));
        processed.remember(claim("c2"));
        processed.remember(claim("c3"));

        assertFalse(processed.contains(claim("c1")));
        assertTrue(processed.contains(claim("c2")));
        assertTrue(processed.contains(claim("c3")));
    }

    @Test
    void theSameClaimIdInAnotherPolicyIsADifferentClaim() {
        BoundedProcessedClaims processed = new BoundedProcessedClaims(10);
        processed.remember(claim("c1"));

        assertFalse(processed.contains(new Claim("c1", "P2", "AUTO-BI", BigDecimal.ONE)));
    }

    private static Claim claim(String claimId) {
        return new Claim(claimId, "P1", "AUTO-BI", BigDecimal.ONE);
    }
}
