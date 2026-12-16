package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.service.QualityGateService;
import com.forgeai.testing.domain.model.QualityGatePolicy;
import com.forgeai.testing.infrastructure.security.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class QualityGateController {

    private final QualityGateService qualityGateService;

    @PostMapping("/testing/quality-gates")
    public ResponseEntity<QualityGatePolicy> createPolicy(
            @RequestBody QualityGateService.QualityGatePolicyCommand command) {
        QualityGatePolicy created = qualityGateService.createPolicy(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                command);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/testing/quality-gates")
    public ResponseEntity<List<QualityGatePolicy>> listPolicies(
            @RequestParam(required = false) UUID projectId) {
        return ResponseEntity.ok(qualityGateService.listPolicies(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                projectId));
    }

    @PutMapping("/testing/quality-gates/{gateId}")
    public ResponseEntity<QualityGatePolicy> updatePolicyPut(
            @PathVariable UUID gateId,
            @RequestBody QualityGateService.QualityGatePolicyCommand command) {
        return ResponseEntity.ok(qualityGateService.updatePolicy(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                gateId,
                command));
    }

    @PatchMapping("/testing/quality-gates/{gateId}")
    public ResponseEntity<QualityGatePolicy> updatePolicyPatch(
            @PathVariable UUID gateId,
            @RequestBody QualityGateService.QualityGatePolicyCommand command) {
        return ResponseEntity.ok(qualityGateService.updatePolicy(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                gateId,
                command));
    }

    @GetMapping("/test-runs/{runId}/quality-gate")
    public ResponseEntity<QualityGateService.QualityGateEvaluationResponse> evaluateQualityGate(
            @PathVariable UUID runId,
            @RequestParam(required = false) UUID policyId,
            @RequestParam(required = false) UUID baselineRunId) {
        return ResponseEntity.ok(qualityGateService.evaluateTestRun(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId,
                policyId,
                baselineRunId));
    }
}
