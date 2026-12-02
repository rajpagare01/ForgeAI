package com.forgeai.project.infrastructure.client.dto;

import java.util.UUID;

public record RemoteOrganizationAssignmentContextDto(
        UUID organizationId,
        UUID teamId,
        boolean teamScopeValid,
        RemoteMemberAssignmentContextDto actor,
        RemoteMemberAssignmentContextDto assignee
) {
}
