package io.github.ggaleano47.coverage.domain;

import java.math.BigDecimal;
import java.util.Objects;

/** Money rules in one place: never double, never negative, at most two decimals. */
public final class Money {

    public static final int SCALE = 2;

    private Money() {
    }

    /** Returns the amount with scale 2, or throws if it is null, not positive or has more than two decimals. */
    public static BigDecimal positive(BigDecimal amount, String name) {
        Objects.requireNonNull(amount, name + " is required");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        if (amount.stripTrailingZeros().scale() > SCALE) {
            throw new IllegalArgumentException(name + " cannot have more than " + SCALE + " decimals");
        }
        return amount.setScale(SCALE);
    }
}
