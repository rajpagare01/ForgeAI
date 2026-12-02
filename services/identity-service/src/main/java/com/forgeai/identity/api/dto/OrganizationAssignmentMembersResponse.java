package com.forgeai.identity.api.dto;

import java.util.List;
import java.util.UUID;

public record OrganizationAssignmentMembersResponse(
        UUID organizationId,
        UUID teamId,
        boolean teamScopeValid,
        boolean canAssign,
        boolean canCreateTasks,
        List<MemberAssignmentContextDto> members
) {
}
