package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.service.IdempotencyService;
import com.forgeai.project.application.service.TraceabilityAggregationService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.ProjectRepositoryLink;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.CreateProjectRepositoryLinkRequest;
import com.forgeai.project.presentation.dto.ProjectRepositoryLinkDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/projects/{projectId}/repositories")
@RequiredArgsConstructor
public class ProjectRepositoryController {

    private final TraceabilityAggregationService traceabilityAggregationService;

    @Autowired(required = false)
    private IdempotencyService idempotencyService;

    @GetMapping
    public ResponseEntity<List<ProjectRepositoryLinkDto>> listRepositories(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(traceabilityAggregationService.listProjectRepositories(orgId, projectId, userId));
    }

    @PostMapping
    public ResponseEntity<ProjectRepositoryLinkDto> linkRepository(
            @PathVariable UUID projectId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateProjectRepositoryLinkRequest request) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to link repositories");
        }
        traceabilityAggregationService.authorizeRepositoryWriteAccess(orgId, projectId, userId);
        UUID wsId = TenantContext.getWorkspaceId();
        String scopeKey = (orgId != null ? "org:" + orgId : (wsId != null ? "ws:" + wsId : "user:" + userId))
                + "|proj:" + projectId + "|user:" + userId;
        ProjectRepositoryLinkDto dto = idempotencyService != null
                ? idempotencyService.executeIdempotent(
                        scopeKey,
                        "LINK_PROJECT_REPOSITORY",
                        idempotencyKey,
                        request,
                        ProjectRepositoryLinkDto.class,
                        HttpStatus.CREATED.value(),
                        () -> ProjectRepositoryLinkDto.from(
                                traceabilityAggregationService.linkRepository(
                                        orgId, projectId, userId, request.repositoryId(), request.repositoryName())))
                : ProjectRepositoryLinkDto.from(traceabilityAggregationService.linkRepository(
                        orgId, projectId, userId, request.repositoryId(), request.repositoryName()));
        return ResponseEntity.status(HttpStatus.CREATED).body(dto);
    }

    @DeleteMapping("/{repositoryId}")
    public ResponseEntity<Void> unlinkRepository(
            @PathVariable UUID projectId,
            @PathVariable UUID repositoryId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        traceabilityAggregationService.unlinkRepository(orgId, projectId, userId, repositoryId);
        return ResponseEntity.noContent().build();
    }
}
