package io.github.ggaleano47.coverage.domain;

import java.util.List;

/** An immutable copy of a policy at one moment. Events carry it so consumers see the policy state. */
public record PolicySnapshot(String policyId, List<Coverage> coverages) {

    public PolicySnapshot {
        coverages = List.copyOf(coverages);
    }
}
