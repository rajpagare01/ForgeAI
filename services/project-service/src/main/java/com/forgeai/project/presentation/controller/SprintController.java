package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.command.CompleteSprintCommand;
import com.forgeai.project.application.command.CreateSprintCommand;
import com.forgeai.project.application.service.SprintApplicationService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.Sprint;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.SprintResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class SprintController {

    private final SprintApplicationService sprintApplicationService;

    @PostMapping("/api/v1/projects/{projectId}/sprints")
    public ResponseEntity<SprintResponse> createSprint(
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateSprintCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create sprints");
        }
        Sprint sprint = sprintApplicationService.createSprint(orgId, projectId, userId, command);
        return ResponseEntity.status(HttpStatus.CREATED).body(SprintResponse.from(sprint));
    }

    @GetMapping("/api/v1/projects/{projectId}/sprints")
    public ResponseEntity<List<SprintResponse>> listSprints(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(sprintApplicationService.listSprints(orgId, projectId, userId));
    }

    @PostMapping("/api/v1/sprints/{sprintId}/start")
    public ResponseEntity<SprintResponse> startSprint(@PathVariable UUID sprintId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to start sprints");
        }
        Sprint started = sprintApplicationService.startSprint(orgId, sprintId, userId);
        return ResponseEntity.ok(SprintResponse.from(started));
    }

    @PostMapping("/api/v1/sprints/{sprintId}/complete")
    public ResponseEntity<SprintResponse> completeSprint(
            @PathVariable UUID sprintId,
            @RequestBody(required = false) CompleteSprintCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to complete sprints");
        }
        SprintResponse completed = sprintApplicationService.completeSprint(
                orgId, sprintId, userId, command != null ? command : new CompleteSprintCommand(null));
        return ResponseEntity.ok(completed);
    }
}
