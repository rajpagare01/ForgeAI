package com.forgeai.sourcecontrol.presentation.controller;

import com.forgeai.sourcecontrol.application.service.GitHubCheckRunPublisher;
import com.forgeai.sourcecontrol.application.service.RepositoryGovernanceService;
import com.forgeai.sourcecontrol.domain.port.ScmProviderPort;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAccessDeniedException;
import com.forgeai.sourcecontrol.infrastructure.security.TenantContext;
import com.forgeai.sourcecontrol.infrastructure.security.TenantContextFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class ScmGovernanceAndChecksController {

    private final GitHubCheckRunPublisher checkRunPublisher;
    private final RepositoryGovernanceService governanceService;

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    public record PublishCheckRunRequest(
            String checkName,
            String headSha,
            String status,
            String conclusion,
            String title,
            String summary,
            List<ScmProviderPort.CheckRunAnnotation> annotations,
            Boolean postSummaryComment
    ) {}

    public record UpdateGovernanceRequest(
            String codeownersContent,
            String branchProtectionJson
    ) {}

    @PostMapping("/api/v1/repositories/{repoId}/pull-requests/{prNumber}/publish-check-run")
    public ResponseEntity<GitHubCheckRunPublisher.CheckRunPublishView> publishCheckRun(
            @PathVariable UUID repoId,
            @PathVariable int prNumber,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(defaultValue = "false") boolean strict,
            @RequestBody PublishCheckRunRequest request) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID wsId = resolveWorkspaceId(workspaceId);
        return ResponseEntity.ok(checkRunPublisher.publishForTenant(
                orgId, wsId, TenantContext.getUserId(), repoId, prNumber, toCommand(request), strict));
    }

    @GetMapping("/api/v1/repositories/{repoId}/pull-requests/{prNumber}/check-runs")
    public ResponseEntity<List<GitHubCheckRunPublisher.CheckRunPublishView>> listCheckRuns(
            @PathVariable UUID repoId,
            @PathVariable int prNumber,
            @RequestParam(required = false) UUID workspaceId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID wsId = resolveWorkspaceId(workspaceId);
        return ResponseEntity.ok(checkRunPublisher.listCheckRuns(
                orgId, wsId, TenantContext.getUserId(), repoId, prNumber));
    }

    @GetMapping("/api/v1/repositories/{repoId}/governance")
    public ResponseEntity<RepositoryGovernanceService.RepositoryGovernanceView> getGovernance(
            @PathVariable UUID repoId,
            @RequestParam(required = false) UUID workspaceId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID wsId = resolveWorkspaceId(workspaceId);
        return ResponseEntity.ok(governanceService.getGovernance(
                orgId, wsId, TenantContext.getUserId(), repoId));
    }

    @PostMapping("/api/v1/repositories/{repoId}/governance/sync")
    public ResponseEntity<RepositoryGovernanceService.RepositoryGovernanceView> syncGovernance(
            @PathVariable UUID repoId,
            @RequestParam(required = false) UUID workspaceId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID wsId = resolveWorkspaceId(workspaceId);
        return ResponseEntity.ok(governanceService.syncGovernanceForTenant(
                orgId, wsId, TenantContext.getUserId(), repoId));
    }

    @PutMapping("/api/v1/repositories/{repoId}/governance")
    public ResponseEntity<RepositoryGovernanceService.RepositoryGovernanceView> updateGovernance(
            @PathVariable UUID repoId,
            @RequestParam(required = false) UUID workspaceId,
            @RequestBody UpdateGovernanceRequest request) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID wsId = resolveWorkspaceId(workspaceId);
        return ResponseEntity.ok(governanceService.saveGovernance(
                orgId, wsId, TenantContext.getUserId(), repoId,
                request.codeownersContent(), request.branchProtectionJson()));
    }

    // Internal endpoints used by ai-service Merge Readiness Engine (with X-ForgeAI-Internal verification)
    @PostMapping({"/internal/repositories/{repoId}/pull-requests/{prNumber}/publish-check-run",
                  "/api/v1/internal/repositories/{repoId}/pull-requests/{prNumber}/publish-check-run"})
    public ResponseEntity<GitHubCheckRunPublisher.CheckRunPublishView> publishCheckRunInternal(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalMarker,
            @PathVariable UUID repoId,
            @PathVariable int prNumber,
            @RequestBody PublishCheckRunRequest request) {
        requireInternalMarker(internalMarker);
        return ResponseEntity.ok(checkRunPublisher.publishFromInternal(repoId, prNumber, toCommand(request)));
    }

    @GetMapping({"/internal/repositories/{repoId}/governance",
                 "/api/v1/internal/repositories/{repoId}/governance"})
    public ResponseEntity<RepositoryGovernanceService.RepositoryGovernanceView> getGovernanceInternal(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalMarker,
            @PathVariable UUID repoId) {
        requireInternalMarker(internalMarker);
        return ResponseEntity.ok(governanceService.getGovernanceInternal(repoId));
    }

    private ScmProviderPort.CheckRunPublishCommand toCommand(PublishCheckRunRequest req) {
        return new ScmProviderPort.CheckRunPublishCommand(
                req.checkName() != null ? req.checkName() : "ForgeAI Merge Readiness",
                req.headSha(),
                req.status() != null ? req.status() : "COMPLETED",
                req.conclusion() != null ? req.conclusion() : "neutral",
                req.title() != null ? req.title() : "ForgeAI Merge Readiness",
                req.summary(),
                req.annotations(),
                Boolean.TRUE.equals(req.postSummaryComment())
        );
    }

    private UUID resolveWorkspaceId(UUID workspaceId) {
        UUID contextWsId = TenantContext.getWorkspaceId();
        if (contextWsId != null) {
            if (workspaceId != null && !workspaceId.equals(contextWsId)) {
                throw new GitHubAccessDeniedException(
                        "Access denied: Requested workspaceId does not match authenticated workspace context");
            }
            return contextWsId;
        }
        return workspaceId;
    }

    private void requireInternalMarker(String internalMarker) {
        if (!TenantContextFilter.isValidInternalSecret(internalSecret, internalMarker)) {
            throw new GitHubAccessDeniedException("Internal service attestation header is required");
        }
    }
}
