package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.command.UpdateRequirementCommand;
import com.forgeai.project.application.service.RequirementApplicationService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.Requirement;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.RequirementResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/requirements")
@RequiredArgsConstructor
public class RequirementController {

    private final RequirementApplicationService requirementApplicationService;

    @GetMapping("/{requirementId}")
    public ResponseEntity<RequirementResponse> getRequirement(@PathVariable UUID requirementId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        Requirement requirement = requirementApplicationService.getRequirementById(orgId, requirementId, userId);
        return ResponseEntity.ok(RequirementResponse.from(requirement));
    }

    @PatchMapping("/{requirementId}")
    public ResponseEntity<RequirementResponse> updateRequirement(
            @PathVariable UUID requirementId,
            @Valid @RequestBody UpdateRequirementCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update requirements");
        }
        Requirement updated = requirementApplicationService.updateRequirement(orgId, requirementId, userId, command);
        return ResponseEntity.ok(RequirementResponse.from(updated));
    }

    @DeleteMapping("/{requirementId}")
    public ResponseEntity<Void> deleteRequirement(@PathVariable UUID requirementId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete requirements");
        }
        requirementApplicationService.deleteRequirement(orgId, requirementId, userId);
        return ResponseEntity.noContent().build();
    }
}
