package com.forgeai.project;

import com.forgeai.project.application.command.CreateProjectCommand;
import com.forgeai.project.application.command.CreateTaskCommand;
import com.forgeai.project.application.service.AuditService;
import com.forgeai.project.application.service.ProjectApplicationService;
import com.forgeai.project.application.service.TaskApplicationService;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.infrastructure.client.AiServiceClient;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.SourceControlClient;
import com.forgeai.project.infrastructure.client.TestingServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteRepositoryDto;
import com.forgeai.project.infrastructure.client.dto.RemoteTestRunDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EnterpriseSearchAuditAndPurgeTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProjectApplicationService projectApplicationService;

    @Autowired
    private TaskApplicationService taskApplicationService;

    @Autowired
    private AuditService auditService;

    @MockBean
    private IdentityServiceClient identityServiceClient;

    @MockBean
    private SourceControlClient sourceControlClient;

    @MockBean
    private TestingServiceClient testingServiceClient;

    @MockBean
    private AiServiceClient aiServiceClient;

    @Value("${forgeai.security.internal-secret:forgeai-dev-internal-secret}")
    private String internalSecret;

    @Test
    void globalSearchAuditExplorerAndGdprPurgeMaintainTenantIsolationAndSecurity() throws Exception {
        UUID wsA = UUID.randomUUID();
        UUID wsB = UUID.randomUUID();
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();

        Project pA = projectApplicationService.createProject(wsA, null, userA,
                new CreateProjectCommand("Phoenix Payment Gateway", "PHX", "PCI billing core", null));
        projectApplicationService.createProject(wsB, null, userB,
                new CreateProjectCommand("Phoenix Secret Rival", "RIV", "Isolated tenant project", null));

        taskApplicationService.createTask(null, pA.getId(), userA, new CreateTaskCommand(
                null, "PHX-101", "Harden Phoenix webhook HMAC", "Verify constant-time digest",
                TaskPriority.HIGH, null, null, null, null, null, null, null, null, null, null, null
        ));

        when(sourceControlClient.listRepositories(wsA, null)).thenReturn(List.of(
                RemoteRepositoryDto.builder()
                        .id(UUID.randomUUID())
                        .name("phoenix-api")
                        .fullName("user/phoenix-api")
                        .defaultBranch("main")
                        .syncStatus("IDLE")
                        .build()
        ));
        when(testingServiceClient.listTestRuns(wsA, null, null, null)).thenReturn(List.of(
                RemoteTestRunDto.builder()
                        .id(UUID.randomUUID())
                        .workflowName("phoenix-ci-suite")
                        .branch("main")
                        .commitSha("deadbeef12345")
                        .status("COMPLETED")
                        .passedTests(10)
                        .failedTests(0)
                        .build()
        ));

        // 1. Global search merges local + downstream matches scoped to workspace A
        mockMvc.perform(get("/api/v1/search")
                        .param("q", "Phoenix")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(4))
                .andExpect(jsonPath("$.countsByType.project").value(1))
                .andExpect(jsonPath("$.countsByType.task").value(1))
                .andExpect(jsonPath("$.countsByType.repository").value(1))
                .andExpect(jsonPath("$.countsByType.test_run").value(1));

        // Cross-tenant search isolation: workspace B never sees workspace A hits
        mockMvc.perform(get("/api/v1/search")
                        .param("q", "Webhook")
                        .header("X-User-Id", userB.toString())
                        .header("X-Workspace-Id", wsB.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(0));

        // 2. Audit Explorer JSON + CSV formula injection sanitization
        auditService.recordEvent(null, wsA, "=CMD|' /C calc'!A0", "FORMULA_TEST", "TASK", "=1+1", "UPDATE", "SUCCESS", Map.of());
        when(identityServiceClient.listAuditEvents(eq(wsA), isNull(), anyInt())).thenReturn(List.of());
        when(sourceControlClient.listAuditEvents(eq(wsA), isNull(), any(), any(), anyInt())).thenReturn(List.of());
        when(testingServiceClient.listAuditEvents(eq(wsA), isNull(), anyInt())).thenReturn(List.of());

        MvcResult csvRes = mockMvc.perform(get("/api/v1/operations/audit-explorer")
                        .param("format", "csv")
                        .header("X-User-Id", userA.toString())
                        .header("X-Workspace-Id", wsA.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andReturn();
        String csvBody = csvRes.getResponse().getContentAsString();
        assertThat(csvBody).contains("'=CMD");
        assertThat(csvBody).contains("'=1+1");

        // 3. GDPR Org purge deletes org data idempotently while keeping immutable audit trail
        UUID orgId = UUID.randomUUID();
        RemoteMemberAssignmentContextDto adminActor = new RemoteMemberAssignmentContextDto(
                userA, "admin", "u@acme.dev", "Admin", "User", "Admin User", "ACTIVE",
                true, "ACTIVE", "OWNER", null, false, Set.of("*"), true, true, true
        );
        when(identityServiceClient.getOrganizationAssignmentContext(eq(orgId), eq(userA), isNull(), isNull()))
                .thenReturn(new RemoteOrganizationAssignmentContextDto(orgId, null, true, adminActor, null));

        Project orgProj = projectApplicationService.createProject(orgId, orgId, userA,
                new CreateProjectCommand("Org GDPR Target", "GDPR", "To be purged", null));
        taskApplicationService.createTask(orgId, orgProj.getId(), userA, new CreateTaskCommand(
                null, "GDPR-1", "Erase PII task", "Confidential",
                TaskPriority.MEDIUM, null, null, null, null, null, null, null, null, null, null, null
        ));

        mockMvc.perform(delete("/internal/purge/" + orgId)
                        .header("X-User-Id", userA.toString())
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alreadyPurged").value(false))
                .andExpect(jsonPath("$.projectsDeleted").value(1));

        // Second call is idempotent
        mockMvc.perform(delete("/internal/purge/" + orgId)
                        .header("X-User-Id", userA.toString())
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alreadyPurged").value(true));

        // Project is gone, immutable audit trail still contains ORGANIZATION_PURGED record
        mockMvc.perform(get("/api/v1/projects/" + orgProj.getId())
                        .header("X-User-Id", userA.toString())
                        .header("X-Org-Id", orgId.toString())
                        .header("X-ForgeAI-Internal", internalSecret))
                .andExpect(status().isNotFound());

        assertThat(auditService.getRecentEventsForTenant(orgId, 20))
                .anyMatch(e -> "ORGANIZATION_PURGED".equals(e.getEventType()));
    }
}
