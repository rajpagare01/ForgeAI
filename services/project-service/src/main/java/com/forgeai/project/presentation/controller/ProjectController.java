package com.forgeai.project.presentation.controller;

import com.forgeai.project.application.command.BulkUpdateTasksCommand;
import com.forgeai.project.application.command.CreateProjectCommand;
import com.forgeai.project.application.command.CreateRequirementCommand;
import com.forgeai.project.application.command.CreateTaskCommand;
import com.forgeai.project.application.command.LinkCodeArtifactCommand;
import com.forgeai.project.application.command.UpdateProjectCommand;
import com.forgeai.project.application.command.UpdateTaskStatusCommand;
import com.forgeai.project.application.service.GitTaskReferenceMatcher;
import com.forgeai.project.application.service.IdempotencyService;
import com.forgeai.project.application.service.ProjectApplicationService;
import com.forgeai.project.application.service.RequirementApplicationService;
import com.forgeai.project.application.service.TaskApplicationService;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.model.CodeLink;
import com.forgeai.project.domain.model.CodeLinkType;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.ProjectRepositoryLink;
import com.forgeai.project.domain.model.Requirement;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskPriority;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.model.TaskType;
import com.forgeai.project.domain.repository.ProjectRepositoryLinkRepository;
import com.forgeai.project.domain.repository.RequirementRepository;
import com.forgeai.project.domain.repository.TaskPage;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.domain.repository.TaskSearchCriteria;
import com.forgeai.project.infrastructure.security.TenantContext;
import com.forgeai.project.presentation.dto.ProjectResponse;
import com.forgeai.project.presentation.dto.RequirementResponse;
import com.forgeai.project.presentation.dto.TaskResponse;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {

    private ProjectApplicationService projectApplicationService;
    private RequirementApplicationService requirementApplicationService;
    private TaskApplicationService taskApplicationService;
    private ProjectRepositoryLinkRepository projectRepositoryLinkRepository;
    private RequirementRepository requirementRepository;
    private TaskRepository taskRepository;
    private com.forgeai.project.domain.repository.CodeLinkRepository codeLinkRepository;
    private IdempotencyService idempotencyService;
    private com.forgeai.project.infrastructure.client.SourceControlClient sourceControlClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setIdempotencyService(IdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSourceControlClient(
            com.forgeai.project.infrastructure.client.SourceControlClient sourceControlClient) {
        this.sourceControlClient = sourceControlClient;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ProjectController(ProjectApplicationService projectApplicationService,
            RequirementApplicationService requirementApplicationService,
            TaskApplicationService taskApplicationService,
            ProjectRepositoryLinkRepository projectRepositoryLinkRepository,
            RequirementRepository requirementRepository,
            TaskRepository taskRepository,
            com.forgeai.project.domain.repository.CodeLinkRepository codeLinkRepository) {
        this.projectApplicationService = projectApplicationService;
        this.requirementApplicationService = requirementApplicationService;
        this.taskApplicationService = taskApplicationService;
        this.projectRepositoryLinkRepository = projectRepositoryLinkRepository;
        this.requirementRepository = requirementRepository;
        this.taskRepository = taskRepository;
        this.codeLinkRepository = codeLinkRepository;
    }

    public ProjectController(ProjectApplicationService projectApplicationService,
            RequirementApplicationService requirementApplicationService,
            TaskApplicationService taskApplicationService) {
        this(projectApplicationService, requirementApplicationService, taskApplicationService, null, null, null, null);
    }

    @PostMapping
    public ResponseEntity<ProjectResponse> createProject(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateProjectCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (orgId == null && userId == null) {
            throw new IllegalArgumentException("Either X-Org-Id or authenticated user context must be provided");
        }
        UUID effectiveWsId = command.workspaceId() != null ? command.workspaceId() : TenantContext.getWorkspaceId();
        String scopeKey = buildScopeKey(orgId, effectiveWsId, userId, null);
        ProjectResponse response = idempotencyService != null
                ? idempotencyService.executeIdempotent(
                        scopeKey,
                        "CREATE_PROJECT",
                        idempotencyKey,
                        command,
                        ProjectResponse.class,
                        HttpStatus.CREATED.value(),
                        () -> enrichProjectResponse(
                                projectApplicationService.createProject(effectiveWsId, orgId, userId, command),
                                orgId))
                : enrichProjectResponse(projectApplicationService.createProject(effectiveWsId, orgId, userId, command),
                        orgId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{projectId}")
    public ResponseEntity<ProjectResponse> getProject(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        Project project = projectApplicationService.getProject(projectId, orgId, userId);
        return ResponseEntity.ok(enrichProjectResponse(project, orgId));
    }

    @PatchMapping("/{projectId}")
    public ResponseEntity<ProjectResponse> updateProject(
            @PathVariable UUID projectId,
            @Valid @RequestBody UpdateProjectCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException(
                    "Authenticated user context (X-User-Id) is required to update projects");
        }
        Project updated = projectApplicationService.updateProject(projectId, orgId, userId, command);
        return ResponseEntity.ok(enrichProjectResponse(updated, updated.getOrganizationId()));
    }

    @DeleteMapping("/{projectId}")
    public ResponseEntity<Void> deleteProject(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException(
                    "Authenticated user context (X-User-Id) is required to delete projects");
        }
        projectApplicationService.deleteProject(projectId, orgId, userId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<List<ProjectResponse>> listProjects(@RequestParam(required = false) UUID workspaceId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        UUID effectiveWsId = workspaceId != null ? workspaceId : TenantContext.getWorkspaceId();
        List<Project> projects = projectApplicationService.listProjects(effectiveWsId, orgId, userId);
        return ResponseEntity.ok(enrichProjectResponses(projects, orgId));
    }

    // Requirements sub-resource
    @PostMapping("/{projectId}/requirements")
    public ResponseEntity<RequirementResponse> createRequirement(
            @PathVariable UUID projectId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateRequirementCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException(
                    "Authenticated user context (X-User-Id) is required to create requirements");
        }
        requirementApplicationService.authorizeRequirementCreation(orgId, projectId, userId);
        String scopeKey = buildScopeKey(orgId, TenantContext.getWorkspaceId(), userId, projectId);
        RequirementResponse response = idempotencyService != null
                ? idempotencyService.executeIdempotent(
                        scopeKey,
                        "CREATE_REQUIREMENT",
                        idempotencyKey,
                        command,
                        RequirementResponse.class,
                        HttpStatus.CREATED.value(),
                        () -> RequirementResponse.from(
                                requirementApplicationService.createRequirement(orgId, projectId, userId, command)))
                : RequirementResponse.from(
                        requirementApplicationService.createRequirement(orgId, projectId, userId, command));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/{projectId}/requirements")
    public ResponseEntity<List<RequirementResponse>> listRequirements(@PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        List<RequirementResponse> list = requirementApplicationService.listRequirements(orgId, projectId, userId)
                .stream()
                .map(RequirementResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(list);
    }

    // Tasks sub-resource under project
    @PostMapping("/{projectId}/tasks")
    public ResponseEntity<TaskResponse> createTask(
            @PathVariable UUID projectId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateTaskCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID reporterId = TenantContext.getUserId();
        if (reporterId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create tasks");
        }
        taskApplicationService.authorizeTaskCreation(orgId, projectId, reporterId, command.assigneeId());
        String scopeKey = buildScopeKey(orgId, TenantContext.getWorkspaceId(), reporterId, projectId);
        TaskResponse response = idempotencyService != null
                ? idempotencyService.executeIdempotent(
                        scopeKey,
                        "CREATE_TASK",
                        idempotencyKey,
                        command,
                        TaskResponse.class,
                        HttpStatus.CREATED.value(),
                        () -> taskApplicationService.toTaskResponse(
                                taskApplicationService.createTask(orgId, projectId, reporterId, command)))
                : taskApplicationService.toTaskResponse(
                        taskApplicationService.createTask(orgId, projectId, reporterId, command));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    private String buildScopeKey(UUID orgId, UUID workspaceId, UUID userId, UUID projectId) {
        String tenantPart = orgId != null ? "org:" + orgId
                : (workspaceId != null ? "ws:" + workspaceId : "user:" + userId);
        String base = projectId != null ? tenantPart + "|proj:" + projectId : tenantPart;
        return userId != null ? base + "|user:" + userId : base;
    }

    @GetMapping("/{projectId}/assignable-members")
    public ResponseEntity<com.forgeai.project.presentation.dto.AssignableMembersResponse> listAssignableMembers(
            @PathVariable UUID projectId) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        return ResponseEntity.ok(taskApplicationService.listAssignableMembers(orgId, projectId, userId));
    }

    @GetMapping("/{projectId}/tasks")
    public ResponseEntity<List<TaskResponse>> listTasks(
            @PathVariable UUID projectId,
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) TaskPriority priority,
            @RequestParam(required = false) TaskType taskType,
            @RequestParam(required = false) UUID assigneeId,
            @RequestParam(required = false) UUID labelId,
            @RequestParam(required = false) UUID sprintId,
            @RequestParam(required = false) Boolean backlogOnly,
            @RequestParam(required = false) UUID milestoneId,
            @RequestParam(required = false) UUID parentTaskId,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        TaskSearchCriteria criteria = TaskSearchCriteria.builder()
                .query(q)
                .status(status)
                .priority(priority)
                .taskType(taskType)
                .assigneeId(assigneeId)
                .labelId(labelId)
                .sprintId(sprintId)
                .backlogOnly(backlogOnly)
                .milestoneId(milestoneId)
                .parentTaskId(parentTaskId)
                .overdue(overdue)
                .sortBy(sortBy)
                .sortDir(sortDir)
                .page(page)
                .size(size)
                .build();

        List<Task> tasks;
        long totalCount;
        int currentPage;
        int pageSize;
        int totalPages;

        if (!criteria.hasFilters()) {
            tasks = taskApplicationService.listTasks(orgId, projectId, userId, status);
            totalCount = tasks.size();
            currentPage = 0;
            pageSize = tasks.size();
            totalPages = tasks.isEmpty() ? 0 : 1;
        } else {
            TaskPage taskPage = taskApplicationService.searchTasks(orgId, projectId, userId, criteria);
            tasks = taskPage.items();
            totalCount = taskPage.totalCount();
            currentPage = taskPage.page();
            pageSize = taskPage.size();
            totalPages = taskPage.totalPages();
        }

        List<TaskResponse> list = toTaskResponses(projectId, orgId, tasks, !criteria.hasFilters() && status == null);
        return ResponseEntity.ok()
                .header("X-Total-Count", String.valueOf(totalCount))
                .header("X-Page", String.valueOf(currentPage))
                .header("X-Page-Size", String.valueOf(pageSize))
                .header("X-Total-Pages", String.valueOf(totalPages))
                .body(list);
    }

    @PostMapping("/{projectId}/tasks/bulk")
    public ResponseEntity<List<TaskResponse>> bulkUpdateTasks(
            @PathVariable UUID projectId,
            @Valid @RequestBody BulkUpdateTasksCommand command) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException(
                    "Authenticated user context (X-User-Id) is required to bulk-update tasks");
        }
        List<Task> updated = taskApplicationService.bulkUpdateTasks(orgId, projectId, userId, command);
        return ResponseEntity.ok(toTaskResponses(projectId, orgId, updated, false));
    }

    protected List<TaskResponse> toTaskResponses(UUID projectId, UUID orgId, List<Task> tasks) {
        return toTaskResponses(projectId, orgId, tasks, false);
    }

    protected List<TaskResponse> toTaskResponses(
            UUID projectId,
            UUID orgId,
            List<Task> tasks,
            boolean fullProjectTaskListLoaded) {
        return taskApplicationService.buildTaskResponses(projectId, orgId, tasks, fullProjectTaskListLoaded);
    }

    public record GitActivityItem(
            String sha,
            String message,
            String branch,
            Integer prNumber,
            @jakarta.validation.constraints.NotNull(message = "repositoryId is required") UUID repositoryId) {
    }

    public record SyncGitActivityRequest(
            List<@Valid GitActivityItem> activities) {
    }

    @PostMapping("/{projectId}/sync-git-activity")
    public ResponseEntity<Map<String, Object>> syncGitActivity(
            @PathVariable UUID projectId,
            @RequestBody(required = false) SyncGitActivityRequest request) {
        UUID orgId = TenantContext.getOrganizationId();
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to sync Git activity");
        }
        Project project = projectApplicationService.getProject(projectId, orgId, userId);
        if (project == null) {
            return ResponseEntity.notFound().build();
        }
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        List<GitActivityItem> items = (request != null && request.activities() != null)
                ? request.activities()
                : List.of();

        // Verify every submitted repositoryId is linked to this project and belongs to
        // the active workspace/org
        java.util.Set<UUID> verifiedRepoIds = new java.util.HashSet<>();
        for (GitActivityItem act : items) {
            if (act.repositoryId() == null) {
                throw new IllegalArgumentException("repositoryId is required for every synced activity item");
            }
            if (verifiedRepoIds.add(act.repositoryId())) {
                if (projectRepositoryLinkRepository != null) {
                    boolean linked = project.getOrganizationId() != null
                            ? projectRepositoryLinkRepository.existsByProjectIdAndRepositoryId(
                                    project.getOrganizationId(), projectId, act.repositoryId())
                            : projectRepositoryLinkRepository.existsByProjectIdAndRepositoryId(projectId,
                                    act.repositoryId());
                    if (!linked) {
                        throw new AccessDeniedException("Repository is not linked to this project.");
                    }
                }
                if (sourceControlClient != null) {
                    var repoOpt = project.getOrganizationId() != null
                            ? sourceControlClient.getRepository(project.getOrganizationId(), act.repositoryId())
                            : sourceControlClient.getRepository(project.getWorkspaceId(), null, act.repositoryId());
                    if (repoOpt.isEmpty()) {
                        throw new AccessDeniedException("Repository is unavailable or outside the active workspace.");
                    }
                }
            }
        }

        List<Task> tasks = taskApplicationService.listTasks(orgId, projectId, userId, null);
        int linkedCount = 0;
        int statusProgressedCount = 0;

        for (Task task : tasks) {
            String key = task.getTaskKey();
            if (key == null || key.isBlank())
                continue;

            Task currentTask = task;
            for (GitActivityItem act : items) {
                boolean matchedInMessage = GitTaskReferenceMatcher.containsExactKey(act.message(), key);
                boolean matchedInBranch = GitTaskReferenceMatcher.containsExactKey(act.branch(), key);
                boolean matched = matchedInMessage || matchedInBranch;

                if (matched) {
                    if (act.sha() != null && !act.sha().isBlank() && codeLinkRepository != null) {
                        if (!codeLinkRepository.existsByTaskIdAndLinkTypeAndExternalRefAndRepositoryId(
                                currentTask.getId(), CodeLinkType.COMMIT, act.sha(), act.repositoryId())) {
                            taskApplicationService.linkCodeArtifact(
                                    orgId,
                                    currentTask.getId(),
                                    userId,
                                    new LinkCodeArtifactCommand(
                                            CodeLinkType.COMMIT,
                                            act.sha(),
                                            act.repositoryId(),
                                            "GIT_SYNC_MANUAL"));
                            linkedCount++;
                        }
                    }
                    if (act.prNumber() != null && codeLinkRepository != null) {
                        String prRef = "PR-#" + act.prNumber();
                        if (!codeLinkRepository.existsByTaskIdAndLinkTypeAndExternalRefAndRepositoryId(
                                currentTask.getId(), CodeLinkType.PULL_REQUEST, prRef, act.repositoryId())) {
                            taskApplicationService.linkCodeArtifact(
                                    orgId,
                                    currentTask.getId(),
                                    userId,
                                    new LinkCodeArtifactCommand(
                                            CodeLinkType.PULL_REQUEST,
                                            prRef,
                                            act.repositoryId(),
                                            "GIT_SYNC_MANUAL"));
                            linkedCount++;
                        }
                    }

                    boolean hasScopedCompletion = matchedInMessage
                            && GitTaskReferenceMatcher.isTaskCompletedInText(act.message(), key);
                    TaskStatus targetStatus = null;
                    if (hasScopedCompletion && currentTask.getStatus() != TaskStatus.DONE) {
                        targetStatus = TaskStatus.DONE;
                    } else if (act.prNumber() != null
                            && (currentTask.getStatus() == TaskStatus.TODO
                                    || currentTask.getStatus() == TaskStatus.IN_PROGRESS)) {
                        targetStatus = TaskStatus.IN_REVIEW;
                    } else if (currentTask.getStatus() == TaskStatus.TODO) {
                        targetStatus = TaskStatus.IN_PROGRESS;
                    }
                    if (targetStatus != null && currentTask.getStatus().canTransitionTo(targetStatus)) {
                        currentTask = taskApplicationService.updateTaskStatus(
                                orgId,
                                currentTask.getId(),
                                userId,
                                new UpdateTaskStatusCommand(targetStatus, currentTask.getVersion()));
                        statusProgressedCount++;
                    }
                }
            }
        }

        return ResponseEntity.ok(Map.of(
                "projectId", projectId,
                "linkedCount", linkedCount,
                "statusProgressedCount", statusProgressedCount,
                "status", "SYNCED"));
    }

    private ProjectResponse enrichProjectResponse(Project project, UUID orgId) {
        if (project == null)
            return null;
        return enrichProjectResponses(List.of(project), orgId).get(0);
    }

    private List<ProjectResponse> enrichProjectResponses(List<Project> projects, UUID orgId) {
        if (projects == null || projects.isEmpty()) {
            return List.of();
        }
        List<UUID> projectIds = projects.stream().map(Project::getId).toList();

        Map<UUID, String> repoNameByProject = new HashMap<>();
        if (projectRepositoryLinkRepository != null) {
            try {
                List<ProjectRepositoryLink> allLinks = orgId != null
                        ? projectRepositoryLinkRepository.findByProjectIdIn(orgId, projectIds)
                        : projectRepositoryLinkRepository.findByProjectIdIn(projectIds);
                if (allLinks != null) {
                    for (ProjectRepositoryLink link : allLinks) {
                        repoNameByProject.putIfAbsent(link.getProjectId(), link.getRepositoryName());
                    }
                }
            } catch (Exception ex) {
                log.debug("Optional batched repo link lookup skipped: {}", ex.getMessage());
            }
        }

        Map<UUID, Integer> reqCountByProject = new HashMap<>();
        if (requirementRepository != null) {
            try {
                List<Requirement> allReqs = orgId != null
                        ? requirementRepository.findAllByOrganizationIdAndProjectIdIn(orgId, projectIds)
                        : requirementRepository.findAllByProjectIdIn(projectIds);
                if (allReqs != null) {
                    for (Requirement r : allReqs) {
                        reqCountByProject.merge(r.getProjectId(), 1, Integer::sum);
                    }
                }
            } catch (Exception ex) {
                log.debug("Optional batched requirement lookup skipped: {}", ex.getMessage());
            }
        }

        Map<UUID, List<Task>> tasksByProject = new HashMap<>();
        if (taskRepository != null) {
            try {
                List<Task> allTasks = orgId != null
                        ? taskRepository.findAllByOrganizationIdAndProjectIdIn(orgId, projectIds)
                        : taskRepository.findAllByProjectIdIn(projectIds);
                if (allTasks != null) {
                    for (Task t : allTasks) {
                        tasksByProject.computeIfAbsent(t.getProjectId(), ignored -> new java.util.ArrayList<>()).add(t);
                    }
                }
            } catch (Exception ex) {
                log.debug("Optional batched task lookup skipped: {}", ex.getMessage());
            }
        }

        return projects.stream().map(project -> {
            String repoName = repoNameByProject.get(project.getId());
            int reqCount = reqCountByProject.getOrDefault(project.getId(), 0);
            List<Task> projectTasks = tasksByProject.getOrDefault(project.getId(), List.of());
            int tCount = projectTasks.size();

            double health;
            if (reqCount == 0 && tCount == 0) {
                health = (repoName != null && !repoName.isBlank()) ? 80.0 : 60.0;
            } else {
                double taskScore = 1.0;
                if (tCount > 0) {
                    double weightedSum = 0.0;
                    for (Task t : projectTasks) {
                        if (t.getStatus() == TaskStatus.DONE)
                            weightedSum += 1.0;
                        else if (t.getStatus() == TaskStatus.IN_REVIEW)
                            weightedSum += 0.8;
                        else if (t.getStatus() == TaskStatus.IN_PROGRESS)
                            weightedSum += 0.5;
                        else if (t.getStatus() == TaskStatus.TODO)
                            weightedSum += 0.25;
                        else
                            weightedSum += 0.0; // BLOCKED
                    }
                    taskScore = weightedSum / tCount;
                }
                double reqCoverage = 1.0;
                if (reqCount > 0 && tCount > 0) {
                    java.util.Set<UUID> coveredReqIds = projectTasks.stream()
                            .map(Task::getRequirementId)
                            .filter(java.util.Objects::nonNull)
                            .collect(Collectors.toSet());
                    reqCoverage = (double) coveredReqIds.size() / reqCount;
                } else if (reqCount > 0) {
                    reqCoverage = 0.3;
                }
                double repoBonus = (repoName != null && !repoName.isBlank()) ? 20.0 : 5.0;
                health = Math.min(100.0, Math.round((45.0 * taskScore + 35.0 * reqCoverage + repoBonus) * 10.0) / 10.0);
            }
            return ProjectResponse.from(project, repoName, reqCount, tCount, health);
        }).collect(Collectors.toList());
    }

    private UUID getRequiredOrgId() {
        UUID orgId = TenantContext.getOrganizationId();
        if (orgId == null) {
            throw new IllegalArgumentException("Missing required X-Org-Id tenant context header");
        }
        return orgId;
    }

    private UUID getRequiredUserId() {
        UUID userId = TenantContext.getUserId();
        if (userId == null) {
            throw new IllegalArgumentException("Missing required X-User-Id authenticated context header");
        }
        return userId;
    }
}
