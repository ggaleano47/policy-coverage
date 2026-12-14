package io.github.ggaleano47.coverage.application;

import io.github.ggaleano47.coverage.application.PolicyEvent.ClaimPaid;
import io.github.ggaleano47.coverage.application.PolicyEvent.PolicyIssued;
import io.github.ggaleano47.coverage.domain.Claim;
import io.github.ggaleano47.coverage.domain.Coverage;
import io.github.ggaleano47.coverage.domain.CoverageNotFoundException;
import io.github.ggaleano47.coverage.domain.CoverageTerms;
import io.github.ggaleano47.coverage.domain.InsufficientCoverageException;
import io.github.ggaleano47.coverage.domain.Money;
import io.github.ggaleano47.coverage.domain.Policy;
import io.github.ggaleano47.coverage.domain.PolicySnapshot;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Issues policies, pays claims and moves coverage between policies. Many request threads call
 * it at the same time.
 *
 * <p>Without the policy lock, two claims of 100 can both read "500 available" and both pay: the
 * coverage pays out more than its limit. With it, each policy changes one operation at a time,
 * and different policies still change in parallel. See docs/adr/0001-one-lock-per-policy.md.
 *
 * <p>Events are published after the lock is released: no I/O while other requests wait.
 */
public class PolicyService {

    // ConcurrentHashMap publishes each new Policy safely to every thread; the Policy's own
    // state is then guarded by its lock.
    private final ConcurrentMap<String, Policy> policies = new ConcurrentHashMap<>();
    private final PolicyLocks locks;
    private final ProcessedClaims processedClaims;
    private final PolicyEventPublisher publisher;

    public PolicyService(PolicyLocks locks, ProcessedClaims processedClaims, PolicyEventPublisher publisher) {
        this.locks = locks;
        this.processedClaims = processedClaims;
        this.publisher = publisher;
    }

    public PolicySnapshot issue(String policyId, List<CoverageTerms> terms) {
        Policy policy = new Policy(policyId, terms);
        if (policies.putIfAbsent(policyId, policy) != null) {
            throw new PolicyAlreadyExistsException(policyId);
        }
        PolicySnapshot snapshot = locks.withLock(policyId, policy::snapshot);
        publisher.publish(List.of(new PolicyIssued(policyId, snapshot)));
        return snapshot;
    }

    /** Pays one claim. Throws if a business rule rejects it. */
    public ClaimResult pay(Claim claim) {
        Policy policy = existing(claim.policyId());
        ClaimPaid event = locks.withLock(claim.policyId(), () -> {
            // Check and remember under the same lock: two copies of one claim can't both pass.
            if (processedClaims.contains(claim)) {
                return null;
            }
            policy.pay(claim.coverageCode(), claim.amount());
            // Remembered only once it is paid: a rejected claim can be sent again later.
            processedClaims.remember(claim);
            return paid(claim, policy.snapshot());
        });
        if (event == null) {
            return ClaimResult.DUPLICATE;
        }
        publisher.publish(List.of(event));
        return ClaimResult.APPLIED;
    }

    /**
     * Pays a bulk of claims for one policy, as a claims file from a partner would arrive. Each
     * claim is applied, a duplicate or rejected on its own. All the events of the bulk are
     * published as one batch.
     */
    public BulkClaimSummary payBulk(String policyId, List<Claim> claims) {
        for (Claim claim : claims) {
            if (!claim.policyId().equals(policyId)) {
                throw new IllegalArgumentException("Claim " + claim.claimId() + " belongs to another policy");
            }
        }
        Policy policy = existing(policyId);
        List<Claim> applied = new ArrayList<>();
        int[] duplicate = {0};
        int[] rejected = {0};
        PolicySnapshot after = locks.withLock(policyId, () -> {
            for (Claim claim : claims) {
                if (processedClaims.contains(claim)) {
                    duplicate[0]++;
                    continue;
                }
                try {
                    policy.pay(claim.coverageCode(), claim.amount());
                    processedClaims.remember(claim);
                    applied.add(claim);
                } catch (InsufficientCoverageException | CoverageNotFoundException e) {
                    rejected[0]++;
                }
            }
            return policy.snapshot();
        });
        if (!applied.isEmpty()) {
            // One snapshot, shared by every event of the batch: cheap in memory.
            publisher.publish(applied.stream().<PolicyEvent>map(claim -> paid(claim, after)).toList());
        }
        return new BulkClaimSummary(applied.size(), duplicate[0], rejected[0]);
    }

    /** Moves available limit of one coverage from one policy to another, all or nothing. */
    public void transferCoverage(String fromPolicyId, String toPolicyId, String coverageCode, BigDecimal amount) {
        if (fromPolicyId.equals(toPolicyId)) {
            throw new IllegalArgumentException("Cannot transfer within the same policy");
        }
        BigDecimal value = Money.positive(amount, "amount");
        Policy from = existing(fromPolicyId);
        Policy to = existing(toPolicyId);
        locks.withLocks(fromPolicyId, toPolicyId, () -> {
            String product = from.releaseLimit(coverageCode, value);
            to.receiveLimit(coverageCode, product, value);
        });
    }

    public List<Coverage> coverages(String policyId) {
        Policy policy = existing(policyId);
        // Reads take the lock too: a HashMap read while another thread writes it can see broken state.
        return locks.withLock(policyId, policy::snapshot).coverages();
    }

    private Policy existing(String policyId) {
        Policy policy = policies.get(policyId);
        if (policy == null) {
            throw new PolicyNotFoundException(policyId);
        }
        return policy;
    }

    private static ClaimPaid paid(Claim claim, PolicySnapshot after) {
        return new ClaimPaid(claim.claimId(), claim.policyId(), claim.coverageCode(), claim.amount(), after);
    }
}
