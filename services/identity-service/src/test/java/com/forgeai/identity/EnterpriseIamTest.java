package com.forgeai.identity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.identity.domain.model.PermissionCode;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.PermissionJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.RoleJpaEntity;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.OutboxEventRepository;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.PasswordResetTokenRepository;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.PermissionRepository;
import com.forgeai.identity.infrastructure.adapter.out.persistence.repository.RoleRepository;
import com.forgeai.identity.infrastructure.security.TotpUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:identityiamdb;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=KEY",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.flyway.enabled=false",
        "forgeai.rabbitmq.enabled=false",
        "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
@ActiveProfiles({"test"})
class EnterpriseIamTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private PermissionRepository permissionRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Value("${forgeai.security.internal-secret:forgeai-dev-internal-secret}")
    private String internalSecret;

    @BeforeEach
    void seedRolesIfMissing() {
        if (roleRepository.findByOrganizationIdIsNullAndName("OWNER").isPresent()) {
            return;
        }
        Set<PermissionJpaEntity> allPerms = new HashSet<>();
        for (PermissionCode pc : PermissionCode.values()) {
            PermissionJpaEntity perm = permissionRepository.findByCode(pc.getValue())
                    .orElseGet(() -> {
                        PermissionJpaEntity p = new PermissionJpaEntity();
                        p.setResource("SYSTEM");
                        p.setAction("ALL");
                        p.setCode(pc.getValue());
                        p.setDescription(pc.getValue());
                        return permissionRepository.save(p);
                    });
            allPerms.add(perm);
        }
        for (String roleName : List.of("OWNER", "ADMIN", "VIEWER")) {
            RoleJpaEntity role = new RoleJpaEntity();
            role.setName(roleName);
            role.setDescription(roleName);
            role.setScope("ORGANIZATION");
            role.setSystemDefined(true);
            role.setCreatedAt(Instant.now());
            role.setUpdatedAt(Instant.now());
            role.setPermissions("VIEWER".equals(roleName) ? Set.of() : new HashSet<>(allPerms));
            roleRepository.save(role);
        }
    }

    private record RegisteredSession(UUID userId, String email, String accessToken, String refreshToken) {}

    private RegisteredSession registerAndLogin(String suffix) throws Exception {
        String email = "iam-" + suffix + "@forgeai.test";
        String username = "iam_" + suffix;
        String password = "Password123!";

        MvcResult regRes = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "username", username,
                                "password", password,
                                "firstName", "Iam",
                                "lastName", "Tester"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID userId = UUID.fromString(objectMapper.readTree(regRes.getResponse().getContentAsString()).get("id").asText());

        MvcResult loginRes = mockMvc.perform(post("/api/v1/auth/login")
                        .header("User-Agent", "ForgeAI-JUnit-Client/1.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "identifier", email,
                                "password", password
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(loginRes.getResponse().getContentAsString());
        return new RegisteredSession(userId, email, json.get("accessToken").asText(), json.get("refreshToken").asText());
    }

    @Test
    void forgotAndResetPasswordRevokesSessionsAndPreventsEnumeration() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        RegisteredSession user = registerAndLogin(suffix);

        mockMvc.perform(post("/api/v1/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "nobody-" + suffix + "@forgeai.test"))))
                .andExpect(status().isAccepted());

        mockMvc.perform(post("/api/v1/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", user.email()))))
                .andExpect(status().isAccepted());

        var events = outboxEventRepository.findAll().stream()
                .filter(e -> "PASSWORD_RESET_REQUESTED".equals(e.getEventType()) && user.userId().toString().equals(e.getAggregateId()))
                .toList();
        assertThat(events).hasSize(1);
        String resetToken = objectMapper.readTree(events.get(0).getPayload()).get("payload").get("resetToken").asText();
        assertThat(resetToken).isNotBlank();
        assertThat(passwordResetTokenRepository.findAll()).isNotEmpty();

        mockMvc.perform(post("/api/v1/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", "wrong-token", "newPassword", "NewPassword123!"))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", resetToken, "newPassword", "NewPassword123!"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("token", resetToken, "newPassword", "AnotherPass123!"))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/users/me/sessions")
                        .header("Authorization", "Bearer " + user.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("identifier", user.email(), "password", "Password123!"))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("identifier", user.email(), "password", "NewPassword123!"))))
                .andExpect(status().isOk());
    }

    @Test
    void totpMfaSetupChallengeAndDisableLifecycle() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        RegisteredSession user = registerAndLogin(suffix);

        MvcResult setupRes = mockMvc.perform(post("/api/v1/users/me/mfa/setup")
                        .header("Authorization", "Bearer " + user.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.otpauthUri").exists())
                .andExpect(jsonPath("$.recoveryCodes.length()").value(8))
                .andReturn();
        JsonNode setupJson = objectMapper.readTree(setupRes.getResponse().getContentAsString());
        String secret = setupJson.get("secret").asText();
        String recoveryCode = setupJson.get("recoveryCodes").get(0).asText();

        String totpCode = TotpUtil.generateCode(secret, Instant.now());
        mockMvc.perform(post("/api/v1/users/me/mfa/verify")
                        .header("Authorization", "Bearer " + user.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", totpCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        MvcResult challengeRes = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("identifier", user.email(), "password", "Password123!"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mfaRequired").value(true))
                .andExpect(jsonPath("$.mfaChallengeToken").isNotEmpty())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andReturn();
        String challengeToken = objectMapper.readTree(challengeRes.getResponse().getContentAsString())
                .get("mfaChallengeToken").asText();

        mockMvc.perform(post("/api/v1/auth/mfa/challenge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("challengeToken", challengeToken, "code", recoveryCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        mockMvc.perform(post("/api/v1/auth/mfa/challenge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("challengeToken", challengeToken, "code", recoveryCode))))
                .andExpect(status().isUnauthorized());

        String freshCode = TotpUtil.generateCode(secret, Instant.now());
        mockMvc.perform(delete("/api/v1/users/me/mfa")
                        .header("Authorization", "Bearer " + user.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("currentPassword", "Password123!", "code", freshCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    void scopedApiKeySessionManagementOrgQuotasAndSsoWorkWithTenantIsolation() throws Exception {
        String s1 = UUID.randomUUID().toString().substring(0, 8);
        String s2 = UUID.randomUUID().toString().substring(0, 8);
        RegisteredSession owner = registerAndLogin(s1);
        RegisteredSession outsider = registerAndLogin(s2);

        MvcResult orgRes = mockMvc.perform(post("/api/v1/organizations")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Enterprise Org " + s1, "slug", "ent-" + s1))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID orgId = UUID.fromString(objectMapper.readTree(orgRes.getResponse().getContentAsString()).get("id").asText());

        MvcResult keyRes = mockMvc.perform(post("/api/v1/api-keys")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "CI Runner Key",
                                "organizationId", orgId,
                                "scopes", List.of("PROJECT_READ")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.apiKey").value(org.hamcrest.Matchers.startsWith("fai_")))
                .andReturn();
        JsonNode keyJson = objectMapper.readTree(keyRes.getResponse().getContentAsString());
        UUID keyId = UUID.fromString(keyJson.get("id").asText());
        String rawKey = keyJson.get("apiKey").asText();

        mockMvc.perform(get("/api/v1/api-keys")
                        .header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].keyHash").doesNotExist())
                .andExpect(jsonPath("$[0].apiKey").doesNotExist());

        mockMvc.perform(post("/internal/api-keys/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("apiKey", rawKey))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/internal/api-keys/verify")
                        .header("X-ForgeAI-Internal", "wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("apiKey", rawKey))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/internal/api-keys/verify")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("apiKey", rawKey))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.userId").value(owner.userId().toString()))
                .andExpect(jsonPath("$.organizationId").value(orgId.toString()));

        mockMvc.perform(delete("/api/v1/api-keys/" + keyId)
                        .header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/internal/api-keys/verify")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("apiKey", rawKey))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));

        MvcResult sessionsRes = mockMvc.perform(get("/api/v1/users/me/sessions")
                        .header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].deviceInfo").value("ForgeAI-JUnit-Client/1.0"))
                .andReturn();
        String ownerSessionId = objectMapper.readTree(sessionsRes.getResponse().getContentAsString()).get(0).get("id").asText();

        mockMvc.perform(delete("/api/v1/users/me/sessions/" + ownerSessionId)
                        .header("Authorization", "Bearer " + outsider.accessToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/organizations/" + orgId + "/quotas")
                        .header("Authorization", "Bearer " + outsider.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("planTier", "PRO", "aiRpmLimit", 120, "aiDailyTokenLimit", 500000))))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/organizations/" + orgId + "/quotas")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("planTier", "ENTERPRISE", "aiRpmLimit", 240, "aiDailyTokenLimit", 1000000, "gatewayRpmLimit", 900))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planTier").value("ENTERPRISE"))
                .andExpect(jsonPath("$.aiRpmLimit").value(240));

        mockMvc.perform(get("/internal/organizations/" + orgId + "/quotas")
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiDailyTokenLimit").value(1000000));

        mockMvc.perform(put("/api/v1/organizations/" + orgId + "/sso")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerType", "OIDC",
                                "issuerUrl", "https://idp.acme.test",
                                "clientId", "acme-client",
                                "clientSecret", "super-secret-value",
                                "domainHint", "acme.test",
                                "enabled", true
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientSecretConfigured").value(true))
                .andExpect(jsonPath("$.clientSecret").doesNotExist());

        mockMvc.perform(get("/api/v1/auth/sso/discover").param("domain", "alice@acme.test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.providerType").value("OIDC"));
    }

    @Test
    void gdprOrgPurgeRequiresOwnerConfirmationMfaAndPreservesImmutableAuditTrail() throws Exception {
        String s1 = UUID.randomUUID().toString().substring(0, 8);
        String s2 = UUID.randomUUID().toString().substring(0, 8);
        RegisteredSession owner = registerAndLogin(s1);
        RegisteredSession outsider = registerAndLogin(s2);

        String orgSlug = "purge-" + s1;
        String domainHint = "purge-" + s1 + ".test";

        MvcResult orgRes = mockMvc.perform(post("/api/v1/organizations")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "Purge Org " + s1, "slug", orgSlug))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID orgId = UUID.fromString(objectMapper.readTree(orgRes.getResponse().getContentAsString()).get("id").asText());

        MvcResult keyRes = mockMvc.perform(post("/api/v1/api-keys")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Purge Check Key",
                                "organizationId", orgId,
                                "scopes", List.of("PROJECT_READ")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        String rawKey = objectMapper.readTree(keyRes.getResponse().getContentAsString()).get("apiKey").asText();

        mockMvc.perform(put("/api/v1/organizations/" + orgId + "/quotas")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "planTier", "ENTERPRISE",
                                "aiRpmLimit", 300,
                                "aiDailyTokenLimit", 2000000
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/organizations/" + orgId + "/sso")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "providerType", "OIDC",
                                "issuerUrl", "https://idp." + domainHint,
                                "clientId", "purge-client",
                                "clientSecret", "purge-secret",
                                "domainHint", domainHint,
                                "enabled", true
                        ))))
                .andExpect(status().isOk());

        MvcResult setupRes = mockMvc.perform(post("/api/v1/users/me/mfa/setup")
                        .header("Authorization", "Bearer " + owner.accessToken()))
                .andExpect(status().isOk())
                .andReturn();
        String mfaSecret = objectMapper.readTree(setupRes.getResponse().getContentAsString()).get("secret").asText();
        mockMvc.perform(post("/api/v1/users/me/mfa/verify")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", TotpUtil.generateCode(mfaSecret, Instant.now())))))
                .andExpect(status().isOk());

        // Non-owner cannot purge organization
        mockMvc.perform(delete("/api/v1/organizations/" + orgId + "/purge")
                        .header("Authorization", "Bearer " + outsider.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("confirmationPhrase", "PURGE " + orgSlug))))
                .andExpect(status().isForbidden());

        // Wrong confirmation phrase rejected
        mockMvc.perform(delete("/api/v1/organizations/" + orgId + "/purge")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("confirmationPhrase", "WRONG-PHRASE"))))
                .andExpect(status().isBadRequest());

        // Missing or wrong MFA code rejected when MFA is enabled
        mockMvc.perform(delete("/api/v1/organizations/" + orgId + "/purge")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "confirmationPhrase", "PURGE " + orgSlug,
                                "mfaCode", "000000"
                        ))))
                .andExpect(status().isUnauthorized());

        // Valid owner purge with confirmation phrase + MFA succeeds
        mockMvc.perform(delete("/api/v1/organizations/" + orgId + "/purge")
                        .header("Authorization", "Bearer " + owner.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "confirmationPhrase", "PURGE " + orgSlug,
                                "mfaCode", TotpUtil.generateCode(mfaSecret, Instant.now())
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizationId").value(orgId.toString()))
                .andExpect(jsonPath("$.status").value("PURGED"))
                .andExpect(jsonPath("$.outboxEventEmitted").value(true));

        var purgeEvents = outboxEventRepository.findAll().stream()
                .filter(e -> "ORGANIZATION_PURGED".equals(e.getEventType()) && orgId.toString().equals(e.getAggregateId()))
                .toList();
        assertThat(purgeEvents).hasSize(1);

        // API key, SSO discovery, and org quota overrides are cleaned up
        mockMvc.perform(post("/internal/api-keys/verify")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("apiKey", rawKey))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));

        mockMvc.perform(get("/api/v1/auth/sso/discover").param("domain", "member@" + domainHint))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/internal/organizations/" + orgId + "/quotas")
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planTier").value("FREE"));

        // Internal audit endpoint rejects unauthenticated calls and preserves ORGANIZATION_PURGED event
        mockMvc.perform(get("/internal/operations/audit-events")
                        .header("X-Org-Id", orgId.toString()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/operations/audit-events")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .header("X-Org-Id", orgId.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("ORGANIZATION_PURGED")));
    }
}
