package com.forgeai.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.application.command.*;
import com.forgeai.project.domain.model.*;
import com.forgeai.project.infrastructure.client.AiServiceClient;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.SourceControlClient;
import com.forgeai.project.infrastructure.client.TestingServiceClient;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.client.dto.RemoteOrganizationAssignmentContextDto;
import com.forgeai.project.infrastructure.persistence.entity.AuditEventEntity;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataAuditEventRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataTaskRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EnterpriseProjectManagementExpansionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private SpringDataWorkspaceRepository workspaceRepository;

    @Autowired
    private SpringDataTaskRepository springDataTaskRepository;

    @Autowired
    private SpringDataAuditEventRepository springDataAuditEventRepository;

    @MockBean
    private IdentityServiceClient identityServiceClient;

    @MockBean
    private SourceControlClient sourceControlClient;

    @MockBean
    private TestingServiceClient testingServiceClient;

    @MockBean
    private AiServiceClient aiServiceClient;

    private final Map<UUID, UUID> orgByUser = new HashMap<>();
    private final Map<UUID, String> roleByUser = new HashMap<>();

    @BeforeEach
    void setupIdentityMock() {
        orgByUser.clear();
        roleByUser.clear();

        when(identityServiceClient.getOrganizationAssignmentContext(any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    UUID orgId = inv.getArgument(0);
                    UUID actorId = inv.getArgument(1);
                    UUID assigneeId = inv.getArgument(2);
                    UUID teamId = inv.getArgument(3);

                    boolean actorMember = actorId != null && Objects.equals(orgByUser.get(actorId), orgId);
                    String actorRole = roleByUser.getOrDefault(actorId, "ADMIN");
                    RemoteMemberAssignmentContextDto actor = new RemoteMemberAssignmentContextDto(
                            actorId,
                            "user-" + (actorId != null ? actorId.toString().substring(0, 6) : "none"),
                            "actor@forgeai.dev",
                            "Alex",
                            "Dev",
                            "Alex Dev",
                            "ACTIVE",
                            actorMember,
                            actorMember ? "ACTIVE" : "NONE",
                            actorRole,
                            null,
                            true,
                            Set.of("PROJECT_READ", "PROJECT_UPDATE", "TASK_ASSIGN"),
                            true,
                            true,
                            true,
                            true
                    );

                    RemoteMemberAssignmentContextDto assignee = null;
                    if (assigneeId != null) {
                        boolean assigneeMember = Objects.equals(orgByUser.get(assigneeId), orgId);
                        assignee = new RemoteMemberAssignmentContextDto(
                                assigneeId,
                                "assignee",
                                "assignee@forgeai.dev",
                                "Sam",
                                "Engineer",
                                "Sam Engineer",
                                "ACTIVE",
                                assigneeMember,
                                assigneeMember ? "ACTIVE" : "NONE",
                                "MEMBER",
                                null,
                                true,
                                Set.of("PROJECT_READ"),
                                false,
                                true,
                                assigneeMember,
                                false
                        );
                    }
                    return new RemoteOrganizationAssignmentContextDto(orgId, teamId, true, actor, assignee);
                });
    }

    private UUID registerOrgUser(UUID orgId, String role) {
        UUID userId = UUID.randomUUID();
        orgByUser.put(userId, orgId);
        roleByUser.put(userId, role);
        return userId;
    }

    private UUID ensurePersonalWorkspace(UUID ownerUserId) {
        WorkspaceJpaEntity ws = workspaceRepository.save(WorkspaceJpaEntity.builder()
                .id(UUID.randomUUID())
                .type("PERSONAL")
                .ownerUserId(ownerUserId)
                .organizationId(null)
                .name("Personal-" + ownerUserId.toString().substring(0, 6))
                .build());
        return ws.getId();
    }

    private UUID createOrgProject(UUID orgId, UUID userId, String key, String name) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/projects")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateProjectCommand(name, key, "Project " + key))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createOrgRequirement(UUID orgId, UUID userId, UUID projectId, String identifier, String title) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/projects/{projectId}/requirements", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateRequirementCommand(identifier, title, "Req desc"))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private JsonNode createOrgTask(UUID orgId, UUID userId, UUID projectId, CreateTaskCommand cmd) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/projects/{projectId}/tasks", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(cmd)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("Phase 1: Full PATCH + Soft Delete excludes rows from active queries while preserving audit trail")
    void projectRequirementTaskPatchAndSoftDeletePreservesAuditTrail() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID userId = registerOrgUser(orgId, "ADMIN");
        UUID projectId = createOrgProject(orgId, userId, "CRUD1", "Initial Name");
        UUID reqId = createOrgRequirement(orgId, userId, projectId, "REQ-1", "Auth Spec");

        // Label creation + listing
        MvcResult labelRes = mockMvc.perform(post("/api/v1/projects/{projectId}/labels", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateLabelCommand("Security", "#ef4444"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Security"))
                .andReturn();
        UUID labelId = UUID.fromString(objectMapper.readTree(labelRes.getResponse().getContentAsString()).get("id").asText());

        // Task create with extended Phase 1 attributes
        JsonNode createdTask = createOrgTask(orgId, userId, projectId, new CreateTaskCommand(
                reqId, "TASK-1", "Implement OAuth", "Initial task desc", TaskPriority.HIGH, userId,
                TaskType.BUG, Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(2, ChronoUnit.DAYS),
                5, new BigDecimal("8.00"), "m", List.of(labelId), null, null, null));
        UUID taskId = UUID.fromString(createdTask.get("id").asText());
        int version = createdTask.get("version").asInt();

        assertThat(createdTask.get("taskType").asText()).isEqualTo("BUG");
        assertThat(createdTask.get("storyPoints").asInt()).isEqualTo(5);
        assertThat(createdTask.get("labels").size()).isEqualTo(1);

        // Stale optimistic lock version rejected on PATCH
        mockMvc.perform(patch("/api/v1/tasks/{taskId}", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskCommand(
                                "Stale Update", null, null, null, null, null, null, null, null, null,
                                null, null, null, null, null, null, null, version + 99,
                                null, null, null, null, null, null, null, null, null))))
                .andExpect(status().isConflict());

        // Valid PATCH Task
        mockMvc.perform(patch("/api/v1/tasks/{taskId}", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskCommand(
                                "Updated OAuth Task", "New desc", TaskPriority.CRITICAL, TaskType.STORY, TaskStatus.IN_PROGRESS,
                                null, null, 8, new BigDecimal("10.00"), new BigDecimal("2.50"),
                                null, null, null, null, null, null, null, version,
                                null, null, null, null, null, null, null, null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Updated OAuth Task"))
                .andExpect(jsonPath("$.priority").value("CRITICAL"))
                .andExpect(jsonPath("$.taskType").value("STORY"))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.storyPoints").value(8))
                .andExpect(jsonPath("$.loggedHours").value(2.5));

        // PATCH Project & Requirement
        mockMvc.perform(patch("/api/v1/projects/{projectId}", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateProjectCommand(
                                "Renamed Enterprise Project", "Updated desc", ProjectStatus.ACTIVE, null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed Enterprise Project"));

        mockMvc.perform(patch("/api/v1/requirements/{reqId}", reqId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateRequirementCommand(
                                "Updated Auth Spec", "New req body", RequirementStatus.ACTIVE, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Updated Auth Spec"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Soft-delete Task -> excluded from GET, row retained with deletedAt, audit preserved
        mockMvc.perform(delete("/api/v1/tasks/{taskId}", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/tasks/{taskId}", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/projects/{projectId}/tasks", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        assertThat(springDataTaskRepository.findById(taskId))
                .isPresent()
                .get()
                .satisfies(entity -> assertThat(entity.getDeletedAt()).isNotNull());

        // Soft-delete Requirement -> excluded from list
        mockMvc.perform(delete("/api/v1/requirements/{reqId}", reqId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/projects/{projectId}/requirements", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Soft-delete Project -> excluded from active queries while audit events remain intact
        mockMvc.perform(delete("/api/v1/projects/{projectId}", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/projects/{projectId}", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isNotFound());

        List<AuditEventEntity> audits = springDataAuditEventRepository
                .findByOrganizationIdOrderByCreatedAtDesc(orgId, PageRequest.of(0, 50));
        assertThat(audits).extracting(AuditEventEntity::getEventType)
                .contains("PROJECT_DELETED", "REQUIREMENT_DELETED", "TASK_DELETED", "TASK_UPDATED");
    }

    @Test
    @DisplayName("Phase 1 & 2: LexoRank reorder, Bulk update, Sprint single-active conflict, and unfinished task rollover")
    void sprintLifecycleReorderAndBulkUpdate() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID userId = registerOrgUser(orgId, "ADMIN");
        UUID projectId = createOrgProject(orgId, userId, "SPR1", "Sprint Project");

        // Create Sprint 1 & Sprint 2
        MvcResult s1Res = mockMvc.perform(post("/api/v1/projects/{projectId}/sprints", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSprintCommand("Sprint 1", "MVP", null, null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sprint1Id = UUID.fromString(objectMapper.readTree(s1Res.getResponse().getContentAsString()).get("id").asText());

        MvcResult s2Res = mockMvc.perform(post("/api/v1/projects/{projectId}/sprints", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSprintCommand("Sprint 2", "Next", null, null))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID sprint2Id = UUID.fromString(objectMapper.readTree(s2Res.getResponse().getContentAsString()).get("id").asText());

        // Start Sprint 1 -> ACTIVE
        mockMvc.perform(post("/api/v1/sprints/{sprintId}/start", sprint1Id)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // Starting Sprint 2 while Sprint 1 is ACTIVE must fail with 409 Conflict
        mockMvc.perform(post("/api/v1/sprints/{sprintId}/start", sprint2Id)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isConflict());

        // Create 2 tasks in Sprint 1
        JsonNode t1 = createOrgTask(orgId, userId, projectId, new CreateTaskCommand(
                null, "SPR-1", "Done Task", null, TaskPriority.MEDIUM, null,
                TaskType.TASK, null, null, 3, null, null, null, sprint1Id, null, null));
        JsonNode t2 = createOrgTask(orgId, userId, projectId, new CreateTaskCommand(
                null, "SPR-2", "Unfinished Task", null, TaskPriority.MEDIUM, null,
                TaskType.TASK, null, null, 5, null, null, null, sprint1Id, null, null));
        UUID t1Id = UUID.fromString(t1.get("id").asText());
        UUID t2Id = UUID.fromString(t2.get("id").asText());

        // Reorder t1 to DONE and move t2 to IN_PROGRESS
        mockMvc.perform(patch("/api/v1/tasks/{taskId}/reorder", t1Id)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ReorderTaskCommand(
                                TaskStatus.DONE, "u", null, null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.boardRank").value("u"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/tasks/bulk", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new BulkUpdateTasksCommand(
                                List.of(t2Id), TaskStatus.IN_PROGRESS, TaskPriority.HIGH, userId, false, null, false, null, false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$[0].priority").value("HIGH"));

        // Complete Sprint 1 rolling unfinished tasks to Sprint 2
        mockMvc.perform(post("/api/v1/sprints/{sprintId}/complete", sprint1Id)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CompleteSprintCommand(sprint2Id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.rolledOverCount").value(1));

        // Verify t2 is in Sprint 2 and t1 remained DONE in Sprint 1
        mockMvc.perform(get("/api/v1/projects/{projectId}/tasks", projectId)
                        .param("sprintId", sprint2Id.toString())
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].taskKey").value("SPR-2"));

        // Now Sprint 2 can start, and completing with null rolls t2 to backlog
        mockMvc.perform(post("/api/v1/sprints/{sprintId}/start", sprint2Id)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/sprints/{sprintId}/complete", sprint2Id)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rolledOverCount").value(1));

        mockMvc.perform(get("/api/v1/projects/{projectId}/tasks", projectId)
                        .param("backlogOnly", "true")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].taskKey").value("SPR-2"));

        // Milestone create + list + update
        MvcResult msRes = mockMvc.perform(post("/api/v1/projects/{projectId}/milestones", projectId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateMilestoneCommand(
                                "v1.0 Launch", "GA milestone", Instant.now().plus(14, ChronoUnit.DAYS)))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID msId = UUID.fromString(objectMapper.readTree(msRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(patch("/api/v1/milestones/{milestoneId}", msId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateMilestoneCommand(
                                null, null, null, MilestoneStatus.COMPLETED, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("Phase 2: Subtask rollups and blocking dependency cycle detection (A -> B -> C -> A returns 409)")
    void subtaskHierarchyAndDependencyCycleRejection() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID userId = registerOrgUser(orgId, "ADMIN");
        UUID projectId = createOrgProject(orgId, userId, "DEP1", "Dependency Project");

        UUID aId = UUID.fromString(createOrgTask(orgId, userId, projectId,
                new CreateTaskCommand(null, "DEP-1", "Task A", null, TaskPriority.HIGH, null)).get("id").asText());
        UUID bId = UUID.fromString(createOrgTask(orgId, userId, projectId,
                new CreateTaskCommand(null, "DEP-2", "Task B", null, TaskPriority.MEDIUM, null,
                        TaskType.TASK, null, null, null, null, null, null, null, null, aId)).get("id").asText());
        UUID cId = UUID.fromString(createOrgTask(orgId, userId, projectId,
                new CreateTaskCommand(null, "DEP-3", "Task C", null, TaskPriority.LOW, null,
                        TaskType.TASK, null, null, null, null, null, null, null, null, bId)).get("id").asText());

        mockMvc.perform(patch("/api/v1/tasks/{taskId}/status", bId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.DONE, null))))
                .andExpect(status().isOk());

        // Task A should report subtaskTotal=1, subtaskDone=1 (direct child B)
        mockMvc.perform(get("/api/v1/tasks/{taskId}", aId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subtaskTotal").value(1))
                .andExpect(jsonPath("$.subtaskDone").value(1));

        // Circular parent assignment: setting A's parent to descendant C -> 409 Conflict
        mockMvc.perform(patch("/api/v1/tasks/{taskId}", aId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskCommand(
                                null, null, null, null, null, null, null, null, null, null,
                                null, null, null, null, cId, null, null, null,
                                null, null, null, null, null, null, null, null, null))))
                .andExpect(status().isConflict());

        // Dependency graph A BLOCKS B, B BLOCKS C -> ok
        MvcResult dep1Res = mockMvc.perform(post("/api/v1/tasks/{taskId}/dependencies", aId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskDependencyCommand(bId, DependencyType.BLOCKS))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID dep1Id = UUID.fromString(objectMapper.readTree(dep1Res.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/tasks/{taskId}/dependencies", bId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskDependencyCommand(cId, DependencyType.BLOCKS))))
                .andExpect(status().isCreated());

        // C BLOCKS A creates A -> B -> C -> A cycle -> 409 Conflict
        mockMvc.perform(post("/api/v1/tasks/{taskId}/dependencies", cId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskDependencyCommand(aId, DependencyType.BLOCKS))))
                .andExpect(status().isConflict());

        // Symmetric cycle A BLOCKED_BY C -> 409 Conflict
        mockMvc.perform(post("/api/v1/tasks/{taskId}/dependencies", aId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateTaskDependencyCommand(cId, DependencyType.BLOCKED_BY))))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/v1/tasks/{taskId}/dependencies", aId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(delete("/api/v1/tasks/{taskId}/dependencies/{depId}", aId, dep1Id)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Phase 3: Comments with @mentions, author/admin checks, Watchers, Activity diffs, Attachments upload/download")
    void collaborationCommentsWatchersActivityAndAttachments() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID authorId = registerOrgUser(orgId, "MEMBER");
        UUID peerMemberId = registerOrgUser(orgId, "MEMBER");
        UUID adminId = registerOrgUser(orgId, "ADMIN");
        UUID projectId = createOrgProject(orgId, adminId, "COL1", "Collab Project");

        UUID taskId = UUID.fromString(createOrgTask(orgId, authorId, projectId,
                new CreateTaskCommand(null, "COL-1", "Review design", null, TaskPriority.HIGH, null)).get("id").asText());

        // Comment with @mentions
        MvcResult commentRes = mockMvc.perform(post("/api/v1/tasks/{taskId}/comments", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", authorId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCommentCommand("Please check @alice and @bob-qa!"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mentions[0]").value("alice"))
                .andExpect(jsonPath("$.mentions[1]").value("bob-qa"))
                .andReturn();
        UUID commentId = UUID.fromString(objectMapper.readTree(commentRes.getResponse().getContentAsString()).get("id").asText());

        // Different regular MEMBER cannot delete another author's comment -> 403
        mockMvc.perform(delete("/api/v1/tasks/{taskId}/comments/{commentId}", taskId, commentId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", peerMemberId.toString()))
                .andExpect(status().isForbidden());

        // Author edits comment -> 200 OK
        mockMvc.perform(patch("/api/v1/tasks/{taskId}/comments/{commentId}", taskId, commentId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", authorId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateCommentCommand("Updated with @charlie"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mentions[0]").value("charlie"));

        // Watchers subscribe + remove self
        mockMvc.perform(post("/api/v1/tasks/{taskId}/watchers", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", peerMemberId.toString()))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/tasks/{taskId}/watchers", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", authorId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(delete("/api/v1/tasks/{taskId}/watchers/me", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", peerMemberId.toString()))
                .andExpect(status().isNoContent());

        // Executable file extension rejected with 400
        MockMultipartFile exeFile = new MockMultipartFile(
                "file", "malware.exe", "application/octet-stream", "MZ".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/tasks/{taskId}/attachments", taskId)
                        .file(exeFile)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", authorId.toString()))
                .andExpect(status().isBadRequest());

        // Safe text attachment upload + download + delete
        MockMultipartFile specFile = new MockMultipartFile(
                "file", "../docs/spec.txt", "text/plain", "Architecture notes".getBytes(StandardCharsets.UTF_8));
        MvcResult uploadRes = mockMvc.perform(multipart("/api/v1/tasks/{taskId}/attachments", taskId)
                        .file(specFile)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", authorId.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileName").value("spec.txt"))
                .andReturn();
        UUID attId = UUID.fromString(objectMapper.readTree(uploadRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(get("/api/v1/tasks/{taskId}/attachments/{attId}/download", taskId, attId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", peerMemberId.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string("Architecture notes"));

        // Status change recorded automatically in Activity Timeline
        mockMvc.perform(patch("/api/v1/tasks/{taskId}/status", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", authorId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.IN_PROGRESS, null))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/tasks/{taskId}/activity", taskId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", authorId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.action=='STATUS_CHANGED')].newValue").value("IN_PROGRESS"))
                .andExpect(jsonPath("$[?(@.action=='COMMENT_ADDED')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.action=='ATTACHMENT_ADDED')].newValue").value("spec.txt"));

        // Admin deletes comment & author deletes attachment
        mockMvc.perform(delete("/api/v1/tasks/{taskId}/comments/{commentId}", taskId, commentId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", adminId.toString()))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/v1/tasks/{taskId}/attachments/{attId}", taskId, attId)
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", authorId.toString()))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("Phase 1 & 4: Paginated multi-filter search and CSV formula-injection neutralization on /export")
    void paginatedSearchMultiFilterAndCsvFormulaInjectionExport() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID userId = registerOrgUser(orgId, "ADMIN");
        UUID projectId = createOrgProject(orgId, userId, "EXP1", "Search & Export Project");

        createOrgTask(orgId, userId, projectId, new CreateTaskCommand(
                null, "EXP-1", "=CMD|'/C calc'!A0", "+SUM(1,2)", TaskPriority.HIGH, userId,
                TaskType.BUG, null, Instant.now().minus(2, ChronoUnit.DAYS), 3, null, null, null, null, null, null));
        createOrgTask(orgId, userId, projectId, new CreateTaskCommand(
                null, "EXP-2", "@malicious", "-danger", TaskPriority.HIGH, userId,
                TaskType.BUG, null, Instant.now().minus(1, ChronoUnit.DAYS), 5, null, null, null, null, null, null));
        createOrgTask(orgId, userId, projectId, new CreateTaskCommand(
                null, "EXP-3", "Normal Feature", "Safe", TaskPriority.LOW, null,
                TaskType.STORY, null, Instant.now().plus(5, ChronoUnit.DAYS), 8, null, null, null, null, null, null));

        // Multi-filter + paginated query
        MvcResult pageRes = mockMvc.perform(get("/api/v1/projects/{projectId}/tasks", projectId)
                        .param("taskType", "BUG")
                        .param("priority", "HIGH")
                        .param("overdue", "true")
                        .param("page", "0")
                        .param("size", "1")
                        .param("sortBy", "dueDate")
                        .param("sortDir", "asc")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "2"))
                .andExpect(header().string("X-Total-Pages", "2"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].taskKey").value("EXP-1"))
                .andReturn();
        assertThat(pageRes.getResponse().getHeader("X-Page-Size")).isEqualTo("1");

        // CSV Export formula injection check
        MvcResult csvRes = mockMvc.perform(get("/api/v1/projects/{projectId}/tasks/export", projectId)
                        .param("format", "csv")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("project-tasks.csv")))
                .andReturn();
        String csv = csvRes.getResponse().getContentAsString();
        assertThat(csv).contains("'=CMD|'/C calc'!A0");
        assertThat(csv).contains("'+SUM(1,2)");
        assertThat(csv).contains("'@malicious");
        assertThat(csv).contains("'-danger");

        // JSON Export check
        mockMvc.perform(get("/api/v1/projects/{projectId}/tasks/export", projectId)
                        .param("format", "json")
                        .param("q", "Normal")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].taskKey").value("EXP-3"));
    }

    @Test
    @DisplayName("Phase 4: Custom Kanban workflow WIP limits, Agile Analytics, SSE board stream & Cross-tenant isolation")
    void workflowWipAnalyticsSseAndCrossTenantIsolation() throws Exception {
        UUID orgA = UUID.randomUUID();
        UUID userA = registerOrgUser(orgA, "ADMIN");
        UUID orgB = UUID.randomUUID();
        UUID userB = registerOrgUser(orgB, "ADMIN");

        UUID projectId = createOrgProject(orgA, userA, "ANL1", "Analytics Project");

        // Workflow defaults auto-seeded -> update IN_PROGRESS WIP limit = 1
        mockMvc.perform(get("/api/v1/projects/{projectId}/workflow", projectId)
                        .header("X-Org-Id", orgA.toString())
                        .header("X-User-Id", userA.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5));

        mockMvc.perform(put("/api/v1/projects/{projectId}/workflow", projectId)
                        .header("X-Org-Id", orgA.toString())
                        .header("X-User-Id", userA.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateWorkflowCommand(List.of(
                                new UpdateWorkflowCommand.WorkflowColumnInput(TaskStatus.TODO, "Backlog", 0, null, false),
                                new UpdateWorkflowCommand.WorkflowColumnInput(TaskStatus.IN_PROGRESS, "Doing", 1, 1, false),
                                new UpdateWorkflowCommand.WorkflowColumnInput(TaskStatus.IN_REVIEW, "Review", 2, 2, false),
                                new UpdateWorkflowCommand.WorkflowColumnInput(TaskStatus.BLOCKED, "Blocked", 3, null, false),
                                new UpdateWorkflowCommand.WorkflowColumnInput(TaskStatus.DONE, "Shipped", 4, null, true)
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1].wipLimit").value(1));

        UUID t1 = UUID.fromString(createOrgTask(orgA, userA, projectId,
                new CreateTaskCommand(null, "ANL-1", "One", null, TaskPriority.MEDIUM, userA)).get("id").asText());
        UUID t2 = UUID.fromString(createOrgTask(orgA, userA, projectId,
                new CreateTaskCommand(null, "ANL-2", "Two", null, TaskPriority.MEDIUM, null)).get("id").asText());
        UUID t3 = UUID.fromString(createOrgTask(orgA, userA, projectId,
                new CreateTaskCommand(null, "ANL-3", "Three", null, TaskPriority.MEDIUM, null)).get("id").asText());

        // Move t1 -> IN_PROGRESS (1/1): no warning
        mockMvc.perform(patch("/api/v1/tasks/{taskId}/status", t1)
                        .header("X-Org-Id", orgA.toString())
                        .header("X-User-Id", userA.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.IN_PROGRESS, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wipWarning").isEmpty());

        // Move t2 -> IN_PROGRESS (2/1): soft wipWarning emitted
        mockMvc.perform(patch("/api/v1/tasks/{taskId}/status", t2)
                        .header("X-Org-Id", orgA.toString())
                        .header("X-User-Id", userA.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.IN_PROGRESS, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wipWarning").value(org.hamcrest.Matchers.containsString("WIP limit exceeded")));

        // Move t3 -> IN_PROGRESS with strictWip=true -> 409 Conflict
        mockMvc.perform(patch("/api/v1/tasks/{taskId}/status", t3)
                        .param("strictWip", "true")
                        .header("X-Org-Id", orgA.toString())
                        .header("X-User-Id", userA.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.IN_PROGRESS, null))))
                .andExpect(status().isConflict());

        // Complete t1 so analytics computes cycle/lead time
        mockMvc.perform(patch("/api/v1/tasks/{taskId}/status", t1)
                        .header("X-Org-Id", orgA.toString())
                        .header("X-User-Id", userA.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateTaskStatusCommand(TaskStatus.DONE, null))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/analytics", projectId)
                        .header("X-Org-Id", orgA.toString())
                        .header("X-User-Id", userA.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTasks").value(3))
                .andExpect(jsonPath("$.completedTasks").value(1))
                .andExpect(jsonPath("$.workloadByAssignee").isNotEmpty());

        // SSE stream subscribes and sends CONNECTED event
        MvcResult sseRes = mockMvc.perform(get("/api/v1/projects/{projectId}/events/stream", projectId)
                        .header("X-Org-Id", orgA.toString())
                        .header("X-User-Id", userA.toString()))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(sseRes.getResponse().getContentAsString()).contains("CONNECTED");

        // Cross-tenant isolation (Org B must NOT access Org A's labels, sprints, milestones, comments, analytics, workflow, export)
        mockMvc.perform(get("/api/v1/projects/{projectId}/labels", projectId)
                        .header("X-Org-Id", orgB.toString())
                        .header("X-User-Id", userB.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/projects/{projectId}/sprints", projectId)
                        .header("X-Org-Id", orgB.toString())
                        .header("X-User-Id", userB.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/projects/{projectId}/milestones", projectId)
                        .header("X-Org-Id", orgB.toString())
                        .header("X-User-Id", userB.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/projects/{projectId}/analytics", projectId)
                        .header("X-Org-Id", orgB.toString())
                        .header("X-User-Id", userB.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/projects/{projectId}/workflow", projectId)
                        .header("X-Org-Id", orgB.toString())
                        .header("X-User-Id", userB.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/projects/{projectId}/tasks/export", projectId)
                        .header("X-Org-Id", orgB.toString())
                        .header("X-User-Id", userB.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/tasks/{taskId}/comments", t1)
                        .header("X-Org-Id", orgB.toString())
                        .header("X-User-Id", userB.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/tasks/{taskId}/comments", t1)
                        .header("X-Org-Id", orgB.toString())
                        .header("X-User-Id", userB.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateCommentCommand("Cross-tenant probe"))))
                .andExpect(status().isNotFound());

        // Personal workspace isolation check on sprints/comments
        UUID owner1 = UUID.randomUUID();
        UUID owner2 = UUID.randomUUID();
        UUID personalWs1 = ensurePersonalWorkspace(owner1);
        ensurePersonalWorkspace(owner2);

        MvcResult pProjRes = mockMvc.perform(post("/api/v1/projects")
                        .header("X-Workspace-Id", personalWs1.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-User-Id", owner1.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateProjectCommand("Personal", "PRS1", null, personalWs1))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID personalProjId = UUID.fromString(objectMapper.readTree(pProjRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/projects/{projectId}/sprints", personalProjId)
                        .header("X-Workspace-Id", personalWs1.toString())
                        .header("X-Workspace-Scope", "PERSONAL")
                        .header("X-User-Id", owner2.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new CreateSprintCommand("Unauthorized Sprint", null, null, null))))
                .andExpect(status().isForbidden());
    }
}
