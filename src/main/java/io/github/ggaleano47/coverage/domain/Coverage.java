package io.github.ggaleano47.coverage.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One coverage of a policy: how much it covers ({@code limit}) and how much was already paid in
 * claims ({@code paid}). Immutable: every change returns a new value, so a snapshot can share
 * these objects safely with other threads.
 */
public record Coverage(String product, String code, BigDecimal limit, BigDecimal paid) {

    public Coverage {
        if (product == null || product.isBlank() || code == null || code.isBlank()) {
            throw new IllegalArgumentException("product and code are required");
        }
        Objects.requireNonNull(limit, "limit is required");
        Objects.requireNonNull(paid, "paid is required");
        if (limit.signum() < 0 || paid.signum() < 0 || paid.compareTo(limit) > 0) {
            throw new IllegalArgumentException("Invalid coverage amounts for " + code);
        }
    }

    static Coverage issue(String product, String code, BigDecimal limit) {
        return new Coverage(product, code, Money.positive(limit, "limit"), BigDecimal.ZERO.setScale(Money.SCALE));
    }

    public BigDecimal available() {
        return limit.subtract(paid);
    }

    Coverage pay(BigDecimal amount) {
        return new Coverage(product, code, limit, paid.add(amount));
    }

    Coverage changeLimit(BigDecimal delta) {
        return new Coverage(product, code, limit.add(delta), paid);
    }
}
