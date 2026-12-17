package com.forgeai.identity.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record LoginResponse(
    String accessToken,
    String refreshToken,
    String tokenType,
    long expiresIn,
    UserDto user,
    Boolean mfaRequired,
    String mfaChallengeToken
) {
    public LoginResponse(String accessToken, String refreshToken, String tokenType, long expiresIn, UserDto user) {
        this(accessToken, refreshToken, tokenType, expiresIn, user, false, null);
    }

    public static LoginResponse mfaChallenge(String mfaChallengeToken, UserDto user) {
        return new LoginResponse(null, null, "Bearer", 0L, user, true, mfaChallengeToken);
    }

    public record UserDto(
        UUID id,
        String username,
        String email,
        String firstName,
        String lastName
    ) {}
}
