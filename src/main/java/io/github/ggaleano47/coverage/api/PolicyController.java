package io.github.ggaleano47.coverage.api;

import io.github.ggaleano47.coverage.application.BulkClaimSummary;
import io.github.ggaleano47.coverage.application.ClaimResult;
import io.github.ggaleano47.coverage.application.PolicyService;
import io.github.ggaleano47.coverage.domain.PolicySnapshot;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PolicyController {

    private final PolicyService service;

    public PolicyController(PolicyService service) {
        this.service = service;
    }

    @PostMapping("/policies")
    public ResponseEntity<IssuedPolicyResponse> issue(@Valid @RequestBody IssuePolicyRequest request) {
        PolicySnapshot policy = service.issue(request.policyId(), request.terms());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new IssuedPolicyResponse(policy.policyId(), policy.coverages().size()));
    }

    @PostMapping("/claims")
    public ResponseEntity<ClaimResponse> pay(@Valid @RequestBody ClaimRequest request) {
        ClaimResult result = service.pay(request.toClaim());
        // 201 when this request paid the claim, 200 when an earlier one already did.
        HttpStatus status = result == ClaimResult.APPLIED ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(new ClaimResponse(request.claimId(), result));
    }

    @PostMapping("/policies/{policyId}/claims/bulk")
    public BulkClaimSummary payBulk(@PathVariable String policyId, @Valid @RequestBody BulkClaimRequest request) {
        return service.payBulk(policyId, request.toClaims(policyId));
    }

    @PostMapping("/coverage-transfers")
    public ResponseEntity<Void> transfer(@Valid @RequestBody TransferRequest request) {
        service.transferCoverage(request.fromPolicyId(), request.toPolicyId(), request.coverageCode(), request.amount());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/policies/{policyId}/coverages")
    public List<CoverageResponse> coverages(@PathVariable String policyId) {
        return service.coverages(policyId).stream().map(CoverageResponse::from).toList();
    }
}
