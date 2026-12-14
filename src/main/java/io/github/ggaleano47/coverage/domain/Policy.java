package io.github.ggaleano47.coverage.domain;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An insurance policy: its coverages and what each one has paid.
 *
 * <p>Not thread-safe on purpose. The domain holds the business rules only; the application
 * layer decides how concurrent requests reach it (one lock per policy). See
 * docs/adr/0001-one-lock-per-policy.md.
 */
public final class Policy {

    private final String id;
    // Keeps the coverages in the order they were issued.
    private final Map<String, Coverage> coverages = new LinkedHashMap<>();

    public Policy(String id, List<CoverageTerms> terms) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("policyId is required");
        }
        if (terms == null || terms.isEmpty()) {
            throw new IllegalArgumentException("A policy needs at least one coverage");
        }
        this.id = id;
        for (CoverageTerms term : terms) {
            Coverage coverage = Coverage.issue(term.product(), term.code(), term.limit());
            if (coverages.putIfAbsent(coverage.code(), coverage) != null) {
                throw new IllegalArgumentException("Duplicate coverage code " + coverage.code());
            }
        }
    }

    public String id() {
        return id;
    }

    /** Pays a claim from one coverage, or throws without changing anything. */
    public void pay(String code, BigDecimal amount) {
        Coverage coverage = existing(code);
        if (amount.compareTo(coverage.available()) > 0) {
            throw new InsufficientCoverageException(id, code, amount, coverage.available());
        }
        coverages.put(code, coverage.pay(amount));
    }

    /** Takes part of a coverage's available limit away, for a transfer. Returns the product. */
    public String releaseLimit(String code, BigDecimal amount) {
        Coverage coverage = existing(code);
        if (amount.compareTo(coverage.available()) > 0) {
            throw new InsufficientCoverageException(id, code, amount, coverage.available());
        }
        coverages.put(code, coverage.changeLimit(amount.negate()));
        return coverage.product();
    }

    /** Adds limit to a coverage, creating it if this policy did not have it. */
    public void receiveLimit(String code, String product, BigDecimal amount) {
        coverages.compute(code, (k, current) -> current == null ? Coverage.issue(product, code, amount) : current.changeLimit(amount));
    }

    public PolicySnapshot snapshot() {
        return new PolicySnapshot(id, List.copyOf(coverages.values()));
    }

    private Coverage existing(String code) {
        Coverage coverage = coverages.get(code);
        if (coverage == null) {
            throw new CoverageNotFoundException(id, code);
        }
        return coverage;
    }
}
