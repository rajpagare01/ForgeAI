package com.forgeai.identity.api.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

public record AddMemberRequest(
        UUID userId,

        String email,

        @NotBlank(message = "Role is required")
        String role
) {
    public AddMemberRequest(UUID userId, String role) {
        this(userId, null, role);
    }
}
