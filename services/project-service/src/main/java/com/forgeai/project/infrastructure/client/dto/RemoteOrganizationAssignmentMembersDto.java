package com.forgeai.project.infrastructure.client.dto;

import java.util.List;
import java.util.UUID;

public record RemoteOrganizationAssignmentMembersDto(
        UUID organizationId,
        UUID teamId,
        boolean teamScopeValid,
        boolean canAssign,
        boolean canCreateTasks,
        List<RemoteMemberAssignmentContextDto> members
) {
}
