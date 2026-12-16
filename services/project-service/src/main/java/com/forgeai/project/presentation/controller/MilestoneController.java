package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.command.CreateMilestoneCommand;
import com.forgeai.project.application.command.UpdateMilestoneCommand;
import com.forgeai.project.application.service.MilestoneApplicationService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.Milestone;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.MilestoneResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class MilestoneController {

    private final MilestoneApplicationService milestoneApplicationService;

    @PostMapping("/api/v1/projects/{projectId}/milestones")
    public ResponseEntity<MilestoneResponse> createMilestone(
            @PathVariable UUID projectId,
            @Valid @RequestBody CreateMilestoneCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create milestones");
        }
        Milestone milestone = milestoneApplicationService.createMilestone(orgId, projectId, userId, command);
        return ResponseEntity.status(HttpStatus.CREATED).body(MilestoneResponse.from(milestone));
    }

    @GetMapping("/api/v1/projects/{projectId}/milestones")
    public ResponseEntity<List<MilestoneResponse>> listMilestones(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        List<MilestoneResponse> list = milestoneApplicationService.listMilestones(orgId, projectId, userId).stream()
                .map(MilestoneResponse::from)
                .toList();
        return ResponseEntity.ok(list);
    }

    @PatchMapping("/api/v1/milestones/{milestoneId}")
    public ResponseEntity<MilestoneResponse> updateMilestone(
            @PathVariable UUID milestoneId,
            @Valid @RequestBody UpdateMilestoneCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update milestones");
        }
        Milestone updated = milestoneApplicationService.updateMilestone(orgId, milestoneId, userId, command);
        return ResponseEntity.ok(MilestoneResponse.from(updated));
    }
}
