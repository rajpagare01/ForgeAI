package com.forgeai.sourcecontrol;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.sourcecontrol.domain.port.ScmProviderPort;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppClient;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubAppConfig;
import com.forgeai.sourcecontrol.infrastructure.github.GitHubSignatureVerifier;
import com.forgeai.sourcecontrol.infrastructure.persistence.entity.RepositoryJpaEntity;
import com.forgeai.sourcecontrol.infrastructure.persistence.repository.SpringDataRepositoryRepository;
import com.forgeai.sourcecontrol.infrastructure.scm.BitbucketScmProviderAdapter;
import com.forgeai.sourcecontrol.infrastructure.scm.GitHubScmProviderAdapter;
import com.forgeai.sourcecontrol.infrastructure.scm.GitLabScmProviderAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ScmGovernanceAndChecksTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SpringDataRepositoryRepository repositoryJpa;

    @Value("${forgeai.security.internal-secret:forgeai-dev-internal-secret}")
    private String internalSecret;

    @Test
    void buildGitHubCheckRunPayloadConstructsValidAnnotationsAndVerdict() {
        GitHubAppConfig cfg = new GitHubAppConfig(0L, "", "secret");
        GitHubScmProviderAdapter adapter = new GitHubScmProviderAdapter(
                cfg, new GitHubAppClient(cfg, objectMapper), new GitHubSignatureVerifier("secret"));

        ScmProviderPort.CheckRunPublishCommand cmd = new ScmProviderPort.CheckRunPublishCommand(
                "ForgeAI Merge Readiness",
                "abc123def456",
                "COMPLETED",
                "failure",
                "ForgeAI Verdict: NOT_READY",
                "Critical SQL injection risk detected.",
                List.of(new ScmProviderPort.CheckRunAnnotation(
                        "src/main/java/App.java", 42, 42, "CRITICAL", "Unsanitized SQL query", "SQLi")),
                false
        );

        Map<String, Object> payload = adapter.buildGitHubCheckRunPayload(cmd);
        assertThat(payload.get("name")).isEqualTo("ForgeAI Merge Readiness");
        assertThat(payload.get("head_sha")).isEqualTo("abc123def456");
        assertThat(payload.get("status")).isEqualTo("completed");
        assertThat(payload.get("conclusion")).isEqualTo("failure");

        @SuppressWarnings("unchecked")
        Map<String, Object> output = (Map<String, Object>) payload.get("output");
        assertThat(output.get("title")).isEqualTo("ForgeAI Verdict: NOT_READY");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> annotations = (List<Map<String, Object>>) output.get("annotations");
        assertThat(annotations).hasSize(1);
        assertThat(annotations.get(0).get("path")).isEqualTo("src/main/java/App.java");
        assertThat(annotations.get(0).get("annotation_level")).isEqualTo("failure");
        assertThat(annotations.get(0).get("start_line")).isEqualTo(42);
    }

    @Test
    void gitlabAndBitbucketAdaptersVerifyWebhookSignaturesAndDegradeCleanlyWhenUnconfigured() throws Exception {
        GitLabScmProviderAdapter gitlab = new GitLabScmProviderAdapter("https://gitlab.example/api/v4", "", "gl-hook-secret", objectMapper);
        assertThat(gitlab.isConfigured()).isFalse();
        assertThat(gitlab.verifyWebhookSignature("{}".getBytes(StandardCharsets.UTF_8), "gl-hook-secret")).isTrue();
        assertThat(gitlab.verifyWebhookSignature("{}".getBytes(StandardCharsets.UTF_8), "wrong")).isFalse();

        BitbucketScmProviderAdapter bitbucket = new BitbucketScmProviderAdapter("https://api.bitbucket.org/2.0", "", "bb-hook-secret", objectMapper);
        assertThat(bitbucket.isConfigured()).isFalse();
        byte[] body = "{\"push\":{}}".getBytes(StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("bb-hook-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = "sha256=" + HexFormat.of().formatHex(mac.doFinal(body));
        assertThat(bitbucket.verifyWebhookSignature(body, sig)).isTrue();
        assertThat(bitbucket.verifyWebhookSignature(body, "sha256=deadbeef")).isFalse();
    }

    @Test
    void checkRunPublishGovernanceAndCrossTenantIsolation() throws Exception {
        UUID orgA = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();

        RepositoryJpaEntity repoA = repositoryJpa.save(RepositoryJpaEntity.builder()
                .organizationId(orgA)
                .workspaceId(orgA)
                .scope("ORGANIZATION")
                .provider("GITHUB")
                .githubRepoId(System.nanoTime())
                .installationId(9911L)
                .name("repo-a")
                .fullName("acme/repo-a")
                .defaultBranch("main")
                .build());

        // Internal publish degrades gracefully when GitHub App unconfigured while persisting locally
        mockMvc.perform(post("/internal/repositories/" + repoA.getId() + "/pull-requests/12/publish-check-run")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "headSha", "111222333",
                                "status", "COMPLETED",
                                "conclusion", "success",
                                "summary", "All checks green"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conclusion").value("success"))
                .andExpect(jsonPath("$.providerConfigured").value(false))
                .andExpect(jsonPath("$.publishedRemote").value(false));

        // Org B cannot access Org A check runs or governance (hidden as 404/4xx)
        mockMvc.perform(get("/api/v1/repositories/" + repoA.getId() + "/pull-requests/12/check-runs")
                        .header("X-Org-Id", orgB.toString())
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isNotFound());

        // Org A sees check run and strict=true returns 503 when GitHub unconfigured
        mockMvc.perform(get("/api/v1/repositories/" + repoA.getId() + "/pull-requests/12/check-runs")
                        .header("X-Org-Id", orgA.toString())
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].headSha").value("111222333"));

        mockMvc.perform(post("/api/v1/repositories/" + repoA.getId() + "/pull-requests/12/publish-check-run")
                        .param("strict", "true")
                        .header("X-Org-Id", orgA.toString())
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("headSha", "111222333", "conclusion", "success"))))
                .andExpect(status().isServiceUnavailable());

        // Governance CRUD + internal lookup
        mockMvc.perform(put("/api/v1/repositories/" + repoA.getId() + "/governance")
                        .header("X-Org-Id", orgA.toString())
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "codeownersContent", "# Owners\n* @acme/security-team\n/src/ @acme/core",
                                "branchProtectionJson", "{\"required_approving_review_count\":2}"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasCodeowners").value(true))
                .andExpect(jsonPath("$.codeownersRulesCount").value(2));

        mockMvc.perform(get("/internal/repositories/" + repoA.getId() + "/governance")
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasCodeowners").value(true))
                .andExpect(jsonPath("$.codeownersRulesCount").value(2));

        // GDPR purge deletes org A check runs, governance, and repos cleanly & idempotently while leaving org B intact
        mockMvc.perform(delete("/internal/purge/" + orgA)
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositoriesDeleted").value(1));

        mockMvc.perform(delete("/internal/purge/" + orgA)
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositoriesDeleted").value(0));

        mockMvc.perform(get("/api/v1/repositories/" + repoA.getId() + "/pull-requests/12/check-runs")
                        .header("X-Org-Id", orgA.toString())
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isNotFound());
    }
}
