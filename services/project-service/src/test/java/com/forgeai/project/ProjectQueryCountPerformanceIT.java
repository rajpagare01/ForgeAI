package com.forgeai.project;

import com.forgeai.project.domain.model.CodeLink;
import com.forgeai.project.domain.model.CodeLinkType;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.ProjectRepositoryLink;
import com.forgeai.project.domain.model.ProjectStatus;
import com.forgeai.project.domain.model.Requirement;
import com.forgeai.project.domain.model.RequirementStatus;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.repository.CodeLinkRepository;
import com.forgeai.project.domain.repository.ProjectRepository;
import com.forgeai.project.domain.repository.ProjectRepositoryLinkRepository;
import com.forgeai.project.domain.repository.RequirementRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.client.SourceControlClient;
import com.forgeai.project.infrastructure.client.dto.RemoteMemberAssignmentContextDto;
import com.forgeai.project.infrastructure.persistence.entity.UserDirectoryJpaEntity;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataUserDirectoryRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.jpa.properties.hibernate.generate_statistics=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProjectQueryCountPerformanceIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private ProjectRepositoryLinkRepository projectRepositoryLinkRepository;

    @Autowired
    private RequirementRepository requirementRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private CodeLinkRepository codeLinkRepository;

    @Autowired
    private SpringDataWorkspaceRepository workspaceRepository;

    @Autowired
    private SpringDataUserDirectoryRepository userDirectoryRepository;

    @MockBean
    private IdentityServiceClient identityServiceClient;

    @MockBean
    private SourceControlClient sourceControlClient;

    @Test
    @DisplayName("Controlled Query & Latency Benchmark: listProjects & listTasks")
    void measureListProjectsAndListTasksQueryCounts() throws Exception {
        UUID orgId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID firstProjectId = null;

        workspaceRepository.saveAndFlush(WorkspaceJpaEntity.builder()
                .id(orgId)
                .type("ORGANIZATION")
                .ownerUserId(ownerId)
                .organizationId(orgId)
                .name("ForgeAI Core Benchmark")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());

        UUID[] assignees = new UUID[5];
        for (int a = 0; a < 5; a++) {
            assignees[a] = UUID.randomUUID();
            userDirectoryRepository.saveAndFlush(UserDirectoryJpaEntity.builder()
                    .id(assignees[a])
                    .email("dev" + a + "@forge.ai")
                    .firstName("Developer")
                    .lastName("Num" + a)
                    .status("ACTIVE")
                    .updatedAt(Instant.now())
                    .build());
        }

        when(identityServiceClient.getUserAssignmentProfile(any()))
                .thenAnswer(inv -> {
                    UUID uid = inv.getArgument(0);
                    return new RemoteMemberAssignmentContextDto(
                            uid, "remote", "remote@forge.ai", "Remote", "Dev", "Remote Dev",
                            "ACTIVE", true, "ACTIVE", "DEVELOPER", null, false,
                            Set.of(), true, true, true, true);
                });

        int projectCount = 10;
        for (int pIdx = 0; pIdx < projectCount; pIdx++) {
            Project project = projectRepository.save(Project.builder()
                    .workspaceId(orgId)
                    .organizationId(orgId)
                    .name("Bench Project " + pIdx)
                    .key("BP" + pIdx)
                    .description("Perf bench")
                    .status(ProjectStatus.ACTIVE)
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build());
            if (pIdx == 0) {
                firstProjectId = project.getId();
            }

            UUID repoId = UUID.randomUUID();
            projectRepositoryLinkRepository.save(ProjectRepositoryLink.builder()
                    .workspaceId(orgId)
                    .organizationId(orgId)
                    .projectId(project.getId())
                    .repositoryId(repoId)
                    .repositoryName("rajpagare01/Repo" + (pIdx % 3))
                    .createdAt(Instant.now())
                    .build());

            Requirement req = requirementRepository.save(Requirement.builder()
                    .workspaceId(orgId)
                    .organizationId(orgId)
                    .projectId(project.getId())
                    .identifier("REQ-" + pIdx + "-1")
                    .title("Requirement " + pIdx)
                    .description("Desc")
                    .status(RequirementStatus.ACTIVE)
                    .createdAt(Instant.now())
                    .updatedAt(Instant.now())
                    .build());

            int tasksForProj = (pIdx == 0) ? 20 : 5;
            for (int tIdx = 0; tIdx < tasksForProj; tIdx++) {
                Task task = taskRepository.save(Task.builder()
                        .workspaceId(orgId)
                        .organizationId(orgId)
                        .projectId(project.getId())
                        .requirementId(req.getId())
                        .taskKey("BP" + pIdx + "-" + (100 + tIdx))
                        .title("Task " + tIdx)
                        .status(TaskStatus.IN_PROGRESS)
                        .priority(TaskPriority.MEDIUM)
                        .assigneeId(assignees[tIdx % assignees.length])
                        .reporterId(ownerId)
                        .createdAt(Instant.now())
                        .updatedAt(Instant.now())
                        .build());
                codeLinkRepository.save(CodeLink.builder()
                        .workspaceId(orgId)
                        .organizationId(orgId)
                        .taskId(task.getId())
                        .linkType(CodeLinkType.BRANCH)
                        .externalRef("feat/bp-" + pIdx + "-" + tIdx)
                        .repositoryId(repoId)
                        .createdBy("MANUAL")
                        .createdAt(Instant.now())
                        .build());
            }
        }

        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        // Warm once to ignore first-request dispatcher init
        mockMvc.perform(get("/api/v1/projects")
                        .header("X-Org-Id", orgId.toString())
                        .header("X-User-Id", ownerId.toString()))
                .andExpect(status().isOk());

        long[] listProjStatements = new long[5];
        long[] listProjNs = new long[5];
        for (int i = 0; i < 5; i++) {
            stats.clear();
            long t0 = System.nanoTime();
            mockMvc.perform(get("/api/v1/projects")
                            .header("X-Org-Id", orgId.toString())
                            .header("X-User-Id", ownerId.toString()))
                    .andExpect(status().isOk());
            listProjNs[i] = System.nanoTime() - t0;
            listProjStatements[i] = stats.getPrepareStatementCount();
        }

        long[] listTasksStatements = new long[5];
        long[] listTasksNs = new long[5];
        for (int i = 0; i < 5; i++) {
            stats.clear();
            long t0 = System.nanoTime();
            mockMvc.perform(get("/api/v1/projects/" + firstProjectId + "/tasks")
                            .header("X-Org-Id", orgId.toString())
                            .header("X-User-Id", ownerId.toString()))
                    .andExpect(status().isOk());
            listTasksNs[i] = System.nanoTime() - t0;
            listTasksStatements[i] = stats.getPrepareStatementCount();
        }

        Arrays.sort(listProjNs);
        Arrays.sort(listTasksNs);
        System.out.printf("BENCHMARK_OUTPUT listProjects(10 projects) statements=%d medianMs=%.2f%n",
                listProjStatements[2], listProjNs[2] / 1_000_000.0);
        System.out.printf("BENCHMARK_OUTPUT listTasks(20 tasks) statements=%d medianMs=%.2f%n",
                listTasksStatements[2], listTasksNs[2] / 1_000_000.0);

        verify(identityServiceClient, times(0)).getUserAssignmentProfile(any());
        // After batching: listProjects uses <= 5 SQL queries; listTasks uses <= 5 queries regardless of item count
        assertThat(listProjStatements[2]).isLessThanOrEqualTo(5);
        assertThat(listTasksStatements[2]).isLessThanOrEqualTo(5);
    }
}
