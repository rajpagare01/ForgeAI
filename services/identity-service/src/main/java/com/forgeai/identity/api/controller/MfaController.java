package com.forgeai.identity.api.controller;

import com.forgeai.identity.api.dto.LoginResponse;
import com.forgeai.identity.application.port.in.AuthenticationUseCase;
import com.forgeai.identity.application.service.MfaService;
import com.forgeai.identity.infrastructure.security.AuthPrincipalResolver;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class MfaController {

    private final MfaService mfaService;
    private final AuthenticationUseCase authenticationUseCase;

    public record VerifyMfaRequest(@NotBlank String code) {}
    public record DisableMfaRequest(@NotBlank String currentPassword, @NotBlank String code) {}
    public record MfaChallengeRequest(@NotBlank String challengeToken, @NotBlank String code) {}

    @GetMapping("/api/v1/users/me/mfa")
    public ResponseEntity<MfaService.MfaStatusResult> getStatus(Authentication authentication) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(mfaService.getStatus(userId));
    }

    @PostMapping("/api/v1/users/me/mfa/setup")
    public ResponseEntity<MfaService.MfaSetupResult> setup(Authentication authentication) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(mfaService.setup(userId));
    }

    @PostMapping("/api/v1/users/me/mfa/verify")
    public ResponseEntity<MfaService.MfaStatusResult> verify(
            Authentication authentication,
            @Valid @RequestBody VerifyMfaRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(mfaService.verifyAndEnable(userId, request.code()));
    }

    @DeleteMapping("/api/v1/users/me/mfa")
    public ResponseEntity<MfaService.MfaStatusResult> disable(
            Authentication authentication,
            @Valid @RequestBody DisableMfaRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        mfaService.disable(userId, request.currentPassword(), request.code());
        return ResponseEntity.ok(new MfaService.MfaStatusResult(false, null, 0));
    }

    @PostMapping("/api/v1/auth/mfa/challenge")
    public ResponseEntity<LoginResponse> completeChallenge(@Valid @RequestBody MfaChallengeRequest request) {
        return ResponseEntity.ok(authenticationUseCase.completeMfaChallenge(request.challengeToken(), request.code()));
    }
}
