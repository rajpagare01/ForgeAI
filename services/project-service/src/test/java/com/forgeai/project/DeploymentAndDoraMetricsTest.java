package com.forgeai.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.application.command.CreateProjectCommand;
import com.forgeai.project.application.service.ProjectApplicationService;
import com.forgeai.project.domain.model.Project;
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
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DeploymentAndDoraMetricsTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProjectApplicationService projectApplicationService;

    @Value("${forgeai.security.internal-secret:forgeai-dev-internal-secret}")
    private String internalSecret;

    @Test
    void deploymentIncidentLifecycleComputesDoraMetricsAndEnforcesTenantIsolation() throws Exception {
        UUID userA = UUID.randomUUID();
        UUID wsA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        UUID wsB = UUID.randomUUID();

        // Create Personal Workspace & Project for user A (workspaceId, organizationId=null, callerUserId, command)
        Project projectA = projectApplicationService.createProject(
                wsA, null, userA,
                new CreateProjectCommand("DORA Project", "DRP", "Tracks releases", null));

        Instant now = Instant.now();

        // 4 Production deployments over 4-day span: 3 SUCCEEDED (one has incident), 1 FAILED -> 2/4 = 50% CFR
        mockMvc.perform(post("/api/v1/projects/" + projectA.getId() + "/deployments")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "environment", "PRODUCTION",
                                "versionTag", "v1.0.0",
                                "commitSha", "aaaa111",
                                "status", "SUCCEEDED",
                                "startedAt", now.minus(3, ChronoUnit.DAYS).minus(2, ChronoUnit.HOURS).toString(),
                                "finishedAt", now.minus(3, ChronoUnit.DAYS).toString()
                        ))))
                .andExpect(status().isCreated());

        MvcResult dep2Res = mockMvc.perform(post("/api/v1/projects/" + projectA.getId() + "/deployments")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "environment", "PRODUCTION",
                                "versionTag", "v1.1.0",
                                "status", "PENDING",
                                "startedAt", now.minus(2, ChronoUnit.DAYS).minus(4, ChronoUnit.HOURS).toString()
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID dep2Id = UUID.fromString(objectMapper.readTree(dep2Res.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(patch("/api/v1/deployments/" + dep2Id + "/status")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "SUCCEEDED",
                                "finishedAt", now.minus(2, ChronoUnit.DAYS).toString()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        mockMvc.perform(post("/api/v1/projects/" + projectA.getId() + "/deployments")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "environment", "PRODUCTION",
                                "versionTag", "v1.2.0",
                                "status", "FAILED",
                                "startedAt", now.minus(1, ChronoUnit.DAYS).minus(1, ChronoUnit.HOURS).toString(),
                                "finishedAt", now.minus(1, ChronoUnit.DAYS).toString()
                        ))))
                .andExpect(status().isCreated());

        // Staging deployment should not dilute Production frequency/CFR
        mockMvc.perform(post("/api/v1/projects/" + projectA.getId() + "/deployments")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "environment", "STAGING",
                                "versionTag", "v1.2.1-rc1",
                                "status", "SUCCEEDED"
                        ))))
                .andExpect(status().isCreated());

        // Incident tied to dep2 resolved in 30 minutes
        Instant detected = now.minus(2, ChronoUnit.DAYS).plus(10, ChronoUnit.MINUTES);
        Instant resolved = detected.plus(30, ChronoUnit.MINUTES);
        MvcResult incRes = mockMvc.perform(post("/api/v1/projects/" + projectA.getId() + "/incidents")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "deploymentId", dep2Id,
                                "severity", "HIGH",
                                "title", "Elevated error rate after v1.1.0",
                                "detectedAt", detected.toString()
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID incId = UUID.fromString(objectMapper.readTree(incRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(patch("/api/v1/incidents/" + incId + "/resolve")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("resolvedAt", resolved.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());

        // Verify DORA metrics: 3 prod deployments -> 2 failed/incident = 66.67% CFR, 30 min MTTR
        mockMvc.perform(get("/api/v1/projects/" + projectA.getId() + "/dora-metrics")
                        .param("days", "30")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalProductionDeployments").value(3))
                .andExpect(jsonPath("$.failedProductionDeployments").value(2))
                .andExpect(jsonPath("$.changeFailureRatePct").value(66.67))
                .andExpect(jsonPath("$.resolvedIncidentsCount").value(1))
                .andExpect(jsonPath("$.medianMttrMinutes").value(30.0))
                .andExpect(jsonPath("$.mttrBand").value("ELITE"));

        // Cross-tenant isolation: User B cannot read or mutate Project A deployments/DORA
        mockMvc.perform(get("/api/v1/projects/" + projectA.getId() + "/dora-metrics")
                        .header("X-User-Id", userB.toString())
                        .header("X-Workspace-Id", wsB.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().is4xxClientError());

        mockMvc.perform(patch("/api/v1/deployments/" + dep2Id + "/status")
                        .header("X-User-Id", userB.toString())
                        .header("X-Workspace-Id", wsB.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ROLLED_BACK\"}"))
                .andExpect(status().is4xxClientError());
    }
}
