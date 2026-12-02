package com.forgeai.identity.api.dto;

import java.util.UUID;

public record OrganizationAssignmentContextResponse(
        UUID organizationId,
        UUID teamId,
        boolean teamScopeValid,
        MemberAssignmentContextDto actor,
        MemberAssignmentContextDto assignee
) {
}
