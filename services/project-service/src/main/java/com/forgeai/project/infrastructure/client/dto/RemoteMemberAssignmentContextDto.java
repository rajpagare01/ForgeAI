package com.forgeai.project.infrastructure.client.dto;

import java.util.Set;
import java.util.UUID;

public record RemoteMemberAssignmentContextDto(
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
        boolean canReceiveTasks,
        Boolean orgAssignAuthority
) {
    public RemoteMemberAssignmentContextDto(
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
        this(
                userId, username, email, firstName, lastName, displayName,
                userStatus, activeOrgMember, membershipStatus, roleName, teamRoleName,
                teamMember, effectivePermissions, canAssignTasks, canCreateTasks, canReceiveTasks, null
        );
    }
}
