package com.forgeai.identity.api.controller;

import com.forgeai.identity.api.dto.MemberAssignmentContextDto;
import com.forgeai.identity.api.dto.OrganizationAssignmentContextResponse;
import com.forgeai.identity.api.dto.OrganizationAssignmentMembersResponse;
import com.forgeai.identity.api.exception.GlobalExceptionHandler;
import com.forgeai.identity.application.service.OrganizationService;
import com.forgeai.identity.infrastructure.security.SecurityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InternalOrganizationAuthorizationController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
class InternalOrganizationAuthorizationControllerTest {

    private static final String TEST_INTERNAL_SECRET = "forgeai-dev-internal-secret";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private OrganizationService organizationService;

    @MockBean
    private JwtDecoder jwtDecoder;

    @Test
    @DisplayName("Internal assignment endpoints reject missing X-ForgeAI-Internal attestation header")
    void rejectsRequestsWithoutInternalAttestation() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();

        mockMvc.perform(get("/internal/v1/organizations/" + orgId + "/assignment-context")
                        .param("actorUserId", actorId.toString()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/v1/organizations/" + orgId + "/assignment-members")
                        .param("actorUserId", actorId.toString())
                        .header("X-ForgeAI-Internal", "forged"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/v1/organizations/" + orgId + "/assignment-members")
                        .param("actorUserId", actorId.toString())
                        .header("X-ForgeAI-Internal", "attested"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Internal assignment endpoints return live organization assignment context and eligible members when attested")
    void allowsAttestedInternalCalls() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID assigneeId = UUID.randomUUID();

        MemberAssignmentContextDto actorDto = new MemberAssignmentContextDto(
                actorId, "pmuser", "pm@forge.ai", "Pat", "Manager", "Pat Manager",
                "ACTIVE", true, "ACTIVE", "PROJECT_MANAGER", null, false,
                Set.of("PROJECT_READ", "PROJECT_UPDATE", "TASK_ASSIGN"),
                true, true, true);
        MemberAssignmentContextDto assigneeDto = new MemberAssignmentContextDto(
                assigneeId, "devuser", "dev@forge.ai", "Dana", "Dev", "Dana Dev",
                "ACTIVE", true, "ACTIVE", "DEVELOPER", null, false,
                Set.of("PROJECT_READ", "PROJECT_UPDATE"),
                false, true, true);

        when(organizationService.getOrganizationAssignmentContext(orgId, actorId, assigneeId, null))
                .thenReturn(new OrganizationAssignmentContextResponse(orgId, null, true, actorDto, assigneeDto));
        when(organizationService.getOrganizationAssignmentMembers(orgId, actorId, null))
                .thenReturn(new OrganizationAssignmentMembersResponse(orgId, null, true, true, true, List.of(assigneeDto)));

        mockMvc.perform(get("/internal/v1/organizations/" + orgId + "/assignment-context")
                        .header("X-ForgeAI-Internal", TEST_INTERNAL_SECRET)
                        .param("actorUserId", actorId.toString())
                        .param("assigneeUserId", assigneeId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actor.canAssignTasks").value(true))
                .andExpect(jsonPath("$.assignee.canReceiveTasks").value(true));

        mockMvc.perform(get("/internal/v1/organizations/" + orgId + "/assignment-members")
                        .header("X-ForgeAI-Internal", TEST_INTERNAL_SECRET)
                        .param("actorUserId", actorId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canAssign").value(true))
                .andExpect(jsonPath("$.members[0].displayName").value("Dana Dev"))
                .andExpect(jsonPath("$.members[0].roleName").value("DEVELOPER"));
    }
}
