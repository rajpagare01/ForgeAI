package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.service.ReleaseAndDoraService;
import com.forgeai.project.infrastructure.security.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class ReleaseController {

    private final ReleaseAndDoraService releaseAndDoraService;

    public record CreateDeploymentRequest(
            UUID repositoryId,
            @NotBlank String environment,
            @NotBlank String versionTag,
            String commitSha,
            String status,
            Instant startedAt,
            Instant finishedAt,
            UUID traceabilitySnapshotId
    ) {}

    public record UpdateDeploymentStatusRequest(
            @NotBlank String status,
            Instant finishedAt
    ) {}

    public record CreateIncidentRequest(
            UUID deploymentId,
            @NotBlank String severity,
            @NotBlank String title,
            Instant detectedAt
    ) {}

    public record ResolveIncidentRequest(
            Instant resolvedAt
    ) {}

    @PostMapping("/api/v1/projects/{projectId}/deployments")
    public ResponseEntity<ReleaseAndDoraService.DeploymentView> createDeployment(
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateDeploymentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(releaseAndDoraService.createDeployment(
                TenantContext.getOrganizationId(),
                projectId,
                TenantContext.getUserId(),
                request.repositoryId(),
                request.environment(),
                request.versionTag(),
                request.commitSha(),
                request.status(),
                request.startedAt(),
                request.finishedAt(),
                request.traceabilitySnapshotId()
        ));
    }

    @GetMapping("/api/v1/projects/{projectId}/deployments")
    public ResponseEntity<List<ReleaseAndDoraService.DeploymentView>> listDeployments(@PathVariable UUID projectId) {
        return ResponseEntity.ok(releaseAndDoraService.listDeployments(
                TenantContext.getOrganizationId(), projectId, TenantContext.getUserId()));
    }

    @PatchMapping("/api/v1/deployments/{deploymentId}/status")
    public ResponseEntity<ReleaseAndDoraService.DeploymentView> updateDeploymentStatus(
            @PathVariable UUID deploymentId,
            @Valid @RequestBody UpdateDeploymentStatusRequest request) {
        return ResponseEntity.ok(releaseAndDoraService.updateDeploymentStatus(
                TenantContext.getOrganizationId(),
                deploymentId,
                TenantContext.getUserId(),
                request.status(),
                request.finishedAt()
        ));
    }

    @PostMapping("/api/v1/projects/{projectId}/incidents")
    public ResponseEntity<ReleaseAndDoraService.IncidentView> createIncident(
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateIncidentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(releaseAndDoraService.createIncident(
                TenantContext.getOrganizationId(),
                projectId,
                TenantContext.getUserId(),
                request.deploymentId(),
                request.severity(),
                request.title(),
                request.detectedAt()
        ));
    }

    @GetMapping("/api/v1/projects/{projectId}/incidents")
    public ResponseEntity<List<ReleaseAndDoraService.IncidentView>> listIncidents(@PathVariable UUID projectId) {
        return ResponseEntity.ok(releaseAndDoraService.listIncidents(
                TenantContext.getOrganizationId(), projectId, TenantContext.getUserId()));
    }

    @PatchMapping("/api/v1/incidents/{incidentId}/resolve")
    public ResponseEntity<ReleaseAndDoraService.IncidentView> resolveIncident(
            @PathVariable UUID incidentId,
            @RequestBody(required = false) ResolveIncidentRequest request) {
        return ResponseEntity.ok(releaseAndDoraService.resolveIncident(
                TenantContext.getOrganizationId(),
                incidentId,
                TenantContext.getUserId(),
                request != null ? request.resolvedAt() : null
        ));
    }

    @GetMapping("/api/v1/projects/{projectId}/dora-metrics")
    public ResponseEntity<ReleaseAndDoraService.DoraMetricsView> getDoraMetrics(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "30") int days) {
        return ResponseEntity.ok(releaseAndDoraService.computeDoraMetrics(
                TenantContext.getOrganizationId(),
                projectId,
                TenantContext.getUserId(),
                days
        ));
    }
}
