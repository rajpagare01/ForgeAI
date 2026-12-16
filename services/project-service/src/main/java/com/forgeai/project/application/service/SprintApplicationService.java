package com.forgeai.project.application.service;

import com.forgeai.project.application.command.CompleteSprintCommand;
import com.forgeai.project.application.command.CreateSprintCommand;
import com.forgeai.project.domain.event.SprintLifecycleEvent;
import com.forgeai.project.domain.event.TaskLifecycleEvent;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.ResourceConflictException;
import com.forgeai.project.domain.exception.ResourceNotFoundException;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.Sprint;
import com.forgeai.project.domain.model.SprintStatus;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.repository.SprintRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.outbox.OutboxService;
import com.forgeai.project.presentation.dto.ProjectBoardEvent;
import com.forgeai.project.presentation.dto.SprintResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class SprintApplicationService {

    private final SprintRepository sprintRepository;
    private final TaskRepository taskRepository;
    private final TaskApplicationService taskApplicationService;
    private final OutboxService outboxService;

    @Autowired(required = false)
    private AuditService auditService;

    @Autowired(required = false)
    private TaskActivityService taskActivityService;

    @Autowired(required = false)
    private ProjectEventStreamService eventStreamService;

    @Transactional
    public Sprint createSprint(UUID organizationId, UUID projectId, UUID userId, CreateSprintCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create sprints");
        }
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        if (command.startDate() != null && command.endDate() != null
                && command.endDate().isBefore(command.startDate())) {
            throw new IllegalArgumentException("Sprint endDate cannot be before startDate");
        }

        Instant now = Instant.now();
        Sprint sprint = Sprint.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(project.getOrganizationId())
                .name(command.name().trim())
                .goal(command.goal())
                .status(SprintStatus.PLANNED)
                .startDate(command.startDate())
                .endDate(command.endDate())
                .createdAt(now)
                .updatedAt(now)
                .build();

        Sprint saved = sprintRepository.save(sprint);
        publishSprintEvent("SPRINT_CREATED", saved, null, null, userId, now);
        recordAudit(saved.getOrganizationId(), saved.getWorkspaceId(), userId,
                "SPRINT_CREATED", "SPRINT", saved.getId().toString(), "CREATE",
                Map.of("projectId", projectId.toString(), "name", saved.getName()));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<SprintResponse> listSprints(UUID organizationId, UUID projectId, UUID userId) {
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        List<Sprint> sprints = sprintRepository.findAllByProjectId(project.getId());
        if (sprints.isEmpty()) {
            return List.of();
        }
        List<UUID> sprintIds = sprints.stream().map(Sprint::getId).toList();
        List<Task> sprintTasks = taskRepository.findAllByProjectIdAndSprintIdIn(project.getId(), sprintIds);

        Map<UUID, List<Task>> tasksBySprint = new HashMap<>();
        for (Task t : sprintTasks) {
            if (t.getSprintId() != null) {
                tasksBySprint.computeIfAbsent(t.getSprintId(), ignored -> new ArrayList<>()).add(t);
            }
        }

        return sprints.stream().map(sprint -> {
            List<Task> tasks = tasksBySprint.getOrDefault(sprint.getId(), List.of());
            int total = tasks.size();
            int done = 0;
            int totalPoints = 0;
            int donePoints = 0;
            for (Task t : tasks) {
                int pts = t.getStoryPoints() != null ? t.getStoryPoints() : 0;
                totalPoints += pts;
                if (t.getStatus() == TaskStatus.DONE) {
                    done++;
                    donePoints += pts;
                }
            }
            return SprintResponse.from(sprint, total, done, totalPoints, donePoints, 0);
        }).toList();
    }

    @Transactional
    public Sprint startSprint(UUID organizationId, UUID sprintId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to start sprints");
        }
        Sprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> new ResourceNotFoundException("Sprint not found: id=" + sprintId));
        Project project = taskApplicationService.resolveProject(organizationId, sprint.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        if (sprint.getStatus() == SprintStatus.COMPLETED) {
            throw new ResourceConflictException("Completed sprint cannot be restarted");
        }
        if (sprint.getStatus() == SprintStatus.ACTIVE) {
            throw new ResourceConflictException("Sprint is already active");
        }

        Optional<Sprint> existingActive = sprintRepository.findByProjectIdAndStatus(project.getId(), SprintStatus.ACTIVE);
        if (existingActive.isPresent() && !existingActive.get().getId().equals(sprint.getId())) {
            throw new ResourceConflictException(
                    "Project already has an active sprint: " + existingActive.get().getName());
        }

        Instant now = Instant.now();
        sprint.setStatus(SprintStatus.ACTIVE);
        if (sprint.getStartDate() == null) {
            sprint.setStartDate(now);
        }
        sprint.setUpdatedAt(now);

        Sprint saved;
        try {
            saved = sprintRepository.save(sprint);
        } catch (DataIntegrityViolationException ex) {
            throw new ResourceConflictException("Project already has an active sprint");
        }

        publishSprintEvent("SPRINT_STARTED", saved, null, null, userId, now);
        recordAudit(saved.getOrganizationId(), saved.getWorkspaceId(), userId,
                "SPRINT_STARTED", "SPRINT", saved.getId().toString(), "START",
                Map.of("projectId", project.getId().toString(), "name", saved.getName()));
        return saved;
    }

    @Transactional
    public SprintResponse completeSprint(
            UUID organizationId,
            UUID sprintId,
            UUID userId,
            CompleteSprintCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to complete sprints");
        }
        Sprint sprint = sprintRepository.findById(sprintId)
                .orElseThrow(() -> new ResourceNotFoundException("Sprint not found: id=" + sprintId));
        Project project = taskApplicationService.resolveProject(organizationId, sprint.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        if (sprint.getStatus() == SprintStatus.COMPLETED) {
            throw new ResourceConflictException("Sprint is already completed");
        }

        UUID nextSprintId = command != null ? command.nextSprintId() : null;
        if (nextSprintId != null) {
            if (nextSprintId.equals(sprintId)) {
                throw new IllegalArgumentException("nextSprintId cannot match the sprint being completed");
            }
            Sprint targetSprint = sprintRepository.findById(nextSprintId)
                    .filter(s -> s.getProjectId().equals(project.getId()))
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Target next sprint not found in project: id=" + nextSprintId));
            if (targetSprint.getStatus() == SprintStatus.COMPLETED) {
                throw new ResourceConflictException("Cannot roll tasks over into an already completed sprint");
            }
        }

        List<Task> sprintTasks = taskRepository.findAllByProjectIdAndSprintId(project.getId(), sprintId);
        int totalTasks = sprintTasks.size();
        int doneTasks = 0;
        int totalPoints = 0;
        int donePoints = 0;
        int rolledOverCount = 0;
        Instant now = Instant.now();
        UUID effectiveOrgId = project.getOrganizationId() != null
                ? project.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");

        List<Task> tasksToRollOver = new ArrayList<>();
        for (Task task : sprintTasks) {
            int pts = task.getStoryPoints() != null ? task.getStoryPoints() : 0;
            totalPoints += pts;
            if (task.getStatus() == TaskStatus.DONE) {
                doneTasks++;
                donePoints += pts;
            } else {
                task.setSprintId(nextSprintId);
                task.setUpdatedAt(now);
                tasksToRollOver.add(task);
                rolledOverCount++;
            }
        }

        if (!tasksToRollOver.isEmpty()) {
            List<Task> updated = taskRepository.saveAll(tasksToRollOver);
            for (Task t : updated) {
                if (taskActivityService != null) {
                    taskActivityService.recordEntry(t, userId, "FIELD_UPDATED", "sprintId", sprintId, nextSprintId);
                }
                outboxService.publish(TaskLifecycleEvent.builder()
                        .eventType("TASK_UPDATED")
                        .taskId(t.getId())
                        .projectId(t.getProjectId())
                        .workspaceId(t.getWorkspaceId())
                        .organizationId(effectiveOrgId)
                        .taskKey(t.getTaskKey())
                        .status(t.getStatus())
                        .priority(t.getPriority())
                        .boardRank(t.getBoardRank())
                        .actorId(userId)
                        .timestamp(now)
                        .build(), "trace-sprint-rollover-" + t.getId());
            }
        }

        sprint.setStatus(SprintStatus.COMPLETED);
        sprint.setCompletedAt(now);
        sprint.setUpdatedAt(now);
        Sprint saved = sprintRepository.save(sprint);

        publishSprintEvent("SPRINT_COMPLETED", saved, nextSprintId, rolledOverCount, userId, now);
        Map<String, Object> auditMeta = new LinkedHashMap<>();
        auditMeta.put("projectId", project.getId().toString());
        auditMeta.put("rolledOverCount", rolledOverCount);
        if (nextSprintId != null) {
            auditMeta.put("nextSprintId", nextSprintId.toString());
        }
        recordAudit(saved.getOrganizationId(), saved.getWorkspaceId(), userId,
                "SPRINT_COMPLETED", "SPRINT", saved.getId().toString(), "COMPLETE", auditMeta);

        return SprintResponse.from(saved, totalTasks, doneTasks, totalPoints, donePoints, rolledOverCount);
    }

    private void publishSprintEvent(
            String eventType,
            Sprint sprint,
            UUID nextSprintId,
            Integer rolledOverCount,
            UUID actorId,
            Instant now) {
        UUID effectiveOrgId = sprint.getOrganizationId() != null
                ? sprint.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");
        outboxService.publish(SprintLifecycleEvent.builder()
                .eventType(eventType)
                .sprintId(sprint.getId())
                .projectId(sprint.getProjectId())
                .workspaceId(sprint.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .sprintName(sprint.getName())
                .status(sprint.getStatus())
                .nextSprintId(nextSprintId)
                .rolledOverCount(rolledOverCount)
                .actorId(actorId)
                .timestamp(now)
                .build(), "trace-sprint-" + sprint.getId());
        if (eventStreamService != null) {
            eventStreamService.publish(new ProjectBoardEvent(
                    "SPRINT_UPDATED",
                    sprint.getProjectId(),
                    sprint.getId(),
                    null,
                    sprint.getStatus() != null ? sprint.getStatus().name() : null,
                    actorId,
                    Map.of("lifecycleEvent", eventType, "sprintName", sprint.getName()),
                    now
            ));
        }
    }

    private void recordAudit(
            UUID organizationId,
            UUID workspaceId,
            UUID actorId,
            String eventType,
            String entityType,
            String entityId,
            String action,
            Map<String, Object> metadata) {
        if (auditService != null) {
            auditService.recordEvent(
                    organizationId,
                    workspaceId,
                    actorId != null ? actorId.toString() : null,
                    eventType,
                    entityType,
                    entityId,
                    action,
                    "SUCCESS",
                    metadata
            );
        }
    }
}
