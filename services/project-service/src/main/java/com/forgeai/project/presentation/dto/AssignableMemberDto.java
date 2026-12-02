package com.forgeai.project.presentation.dto;

import java.util.UUID;

public record AssignableMemberDto(
        UUID userId,
        String displayName,
        String username,
        String email,
        String role,
        String teamRole
) {
}
