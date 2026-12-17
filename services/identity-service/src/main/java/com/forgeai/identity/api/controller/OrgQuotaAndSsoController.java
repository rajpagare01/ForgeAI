package com.forgeai.identity.api.controller;

import com.forgeai.identity.application.service.OrgQuotaAndSsoService;
import com.forgeai.identity.infrastructure.security.AuthPrincipalResolver;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class OrgQuotaAndSsoController {

    private final OrgQuotaAndSsoService orgQuotaAndSsoService;
    private final com.forgeai.identity.application.service.OrganizationPurgeService organizationPurgeService;

    public record PurgeOrganizationRequest(
            @NotBlank String confirmationPhrase,
            String mfaCode
    ) {}

    public record UpdateOrgQuotasRequest(
            @NotBlank String planTier,
            Integer aiRpmLimit,
            Long aiDailyTokenLimit,
            Integer gatewayRpmLimit
    ) {}

    public record UpsertSsoProviderRequest(
            UUID id,
            @NotBlank String providerType,
            String issuerUrl,
            String clientId,
            String clientSecret,
            String metadataXml,
            String domainHint,
            Boolean enabled
    ) {}

    @GetMapping("/api/v1/organizations/{orgId}/quotas")
    public ResponseEntity<OrgQuotaAndSsoService.OrgQuotaView> getOrgQuotas(
            Authentication authentication,
            @PathVariable UUID orgId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(orgQuotaAndSsoService.getQuotasForMember(orgId, userId));
    }

    @PutMapping("/api/v1/organizations/{orgId}/quotas")
    public ResponseEntity<OrgQuotaAndSsoService.OrgQuotaView> updateOrgQuotas(
            Authentication authentication,
            @PathVariable UUID orgId,
            @Valid @RequestBody UpdateOrgQuotasRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(orgQuotaAndSsoService.updateQuotas(
                orgId,
                userId,
                request.planTier(),
                request.aiRpmLimit(),
                request.aiDailyTokenLimit(),
                request.gatewayRpmLimit()));
    }

    @GetMapping("/api/v1/organizations/{orgId}/sso")
    public ResponseEntity<List<OrgQuotaAndSsoService.SsoProviderView>> listSsoProviders(
            Authentication authentication,
            @PathVariable UUID orgId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(orgQuotaAndSsoService.listSsoProviders(orgId, userId));
    }

    @PutMapping("/api/v1/organizations/{orgId}/sso")
    public ResponseEntity<OrgQuotaAndSsoService.SsoProviderView> upsertSsoProvider(
            Authentication authentication,
            @PathVariable UUID orgId,
            @Valid @RequestBody UpsertSsoProviderRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(orgQuotaAndSsoService.upsertSsoProvider(
                orgId,
                userId,
                request.id(),
                request.providerType(),
                request.issuerUrl(),
                request.clientId(),
                request.clientSecret(),
                request.metadataXml(),
                request.domainHint(),
                request.enabled()));
    }

    @DeleteMapping("/api/v1/organizations/{orgId}/sso/{providerId}")
    public ResponseEntity<Void> deleteSsoProvider(
            Authentication authentication,
            @PathVariable UUID orgId,
            @PathVariable UUID providerId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        orgQuotaAndSsoService.deleteSsoProvider(orgId, userId, providerId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/auth/sso/discover")
    public ResponseEntity<OrgQuotaAndSsoService.SsoDiscoveryView> discoverSso(@RequestParam String domain) {
        return ResponseEntity.ok(orgQuotaAndSsoService.discoverByDomain(domain));
    }

    @DeleteMapping("/api/v1/organizations/{orgId}/purge")
    public ResponseEntity<com.forgeai.identity.application.service.OrganizationPurgeService.OrgPurgeResult> purgeOrganization(
            Authentication authentication,
            @PathVariable UUID orgId,
            @Valid @RequestBody PurgeOrganizationRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(organizationPurgeService.purgeOrganization(
                orgId, userId, request.confirmationPhrase(), request.mfaCode()));
    }
}
