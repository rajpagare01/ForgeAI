package com.forgeai.identity.api.dto;

import java.util.Set;
import java.util.UUID;

public record MemberAssignmentContextDto(
        UUID userId,
        String username,
        String email,
        String firstName,
        String lastName,
        String displayName,
        String userStatus,
        boolean activeOrgMember,
        String membershipStatus,
        String roleName,
        String teamRoleName,
        boolean teamMember,
        Set<String> effectivePermissions,
        boolean canAssignTasks,
        boolean canCreateTasks,
        boolean canReceiveTasks
) {
}
