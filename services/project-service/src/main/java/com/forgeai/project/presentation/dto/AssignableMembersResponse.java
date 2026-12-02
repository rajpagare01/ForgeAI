package com.forgeai.project.presentation.dto;

import java.util.List;
import java.util.UUID;

public record AssignableMembersResponse(
        UUID projectId,
        UUID workspaceId,
        UUID organizationId,
        UUID teamId,
        boolean canAssign,
        boolean canCreateTasks,
        List<AssignableMemberDto> members
) {
}
