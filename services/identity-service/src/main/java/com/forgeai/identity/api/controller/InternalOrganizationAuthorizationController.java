package com.forgeai.identity.api.controller;

import com.forgeai.identity.api.dto.MemberAssignmentContextDto;
import com.forgeai.identity.api.dto.OrganizationAssignmentContextResponse;
import com.forgeai.identity.api.dto.OrganizationAssignmentMembersResponse;
import com.forgeai.identity.application.service.OrganizationService;
import com.forgeai.identity.domain.exception.OrganizationAccessDeniedException;
import com.forgeai.identity.infrastructure.security.SecurityConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping({"/internal/v1", "/api/v1/internal"})
@RequiredArgsConstructor
public class InternalOrganizationAuthorizationController {

    private final OrganizationService organizationService;

    @Value("${forgeai.security.internal-secret:}")
    private String internalSecret = "";

    @GetMapping("/organizations/{organizationId}/assignment-context")
    public ResponseEntity<OrganizationAssignmentContextResponse> getOrganizationAssignmentContext(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalMarker,
            @PathVariable UUID organizationId,
            @RequestParam UUID actorUserId,
            @RequestParam(required = false) UUID assigneeUserId,
            @RequestParam(required = false) UUID teamId) {
        requireInternalMarker(internalMarker);
        return ResponseEntity.ok(organizationService.getOrganizationAssignmentContext(
                organizationId, actorUserId, assigneeUserId, teamId));
    }

    @GetMapping("/organizations/{organizationId}/assignment-members")
    public ResponseEntity<OrganizationAssignmentMembersResponse> getOrganizationAssignmentMembers(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalMarker,
            @PathVariable UUID organizationId,
            @RequestParam UUID actorUserId,
            @RequestParam(required = false) UUID teamId) {
        requireInternalMarker(internalMarker);
        return ResponseEntity.ok(organizationService.getOrganizationAssignmentMembers(
                organizationId, actorUserId, teamId));
    }

    @GetMapping("/users/{userId}/assignment-profile")
    public ResponseEntity<MemberAssignmentContextDto> getUserAssignmentProfile(
            @RequestHeader(value = "X-ForgeAI-Internal", required = false) String internalMarker,
            @PathVariable UUID userId) {
        requireInternalMarker(internalMarker);
        return ResponseEntity.ok(organizationService.getUserAssignmentProfile(userId));
    }

    private void requireInternalMarker(String internalMarker) {
        if (!SecurityConfig.isValidInternalSecret(internalSecret, internalMarker)) {
            throw new OrganizationAccessDeniedException("Internal service attestation header is required");
        }
    }
}
