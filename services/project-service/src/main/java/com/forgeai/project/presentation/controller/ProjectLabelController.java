package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.command.CreateLabelCommand;
import com.forgeai.project.application.service.ProjectLabelApplicationService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.ProjectLabel;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.ProjectLabelResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/labels")
@RequiredArgsConstructor
public class ProjectLabelController {

    private final ProjectLabelApplicationService projectLabelApplicationService;

    @PostMapping
    public ResponseEntity<ProjectLabelResponse> createLabel(
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateLabelCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create labels");
        }
        ProjectLabel created = projectLabelApplicationService.createLabel(orgId, projectId, userId, command);
        return ResponseEntity.status(HttpStatus.CREATED).body(ProjectLabelResponse.from(created));
    }

    @GetMapping
    public ResponseEntity<List<ProjectLabelResponse>> listLabels(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        List<ProjectLabelResponse> list = projectLabelApplicationService.listLabels(orgId, projectId, userId).stream()
                .map(ProjectLabelResponse::from)
                .toList();
        return ResponseEntity.ok(list);
    }

    @DeleteMapping("/{labelId}")
    public ResponseEntity<Void> deleteLabel(
            @PathVariable UUID projectId,
            @PathVariable UUID labelId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete labels");
        }
        projectLabelApplicationService.deleteLabel(orgId, projectId, labelId, userId);
        return ResponseEntity.noContent().build();
    }
}
