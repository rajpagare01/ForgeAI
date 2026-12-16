package com.forgeai.project.application.service;

import com.forgeai.project.application.command.CreateTaskDependencyCommand;
import com.forgeai.project.domain.event.TaskLifecycleEvent;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.DuplicateResourceException;
import com.forgeai.project.domain.exception.ResourceConflictException;
import com.forgeai.project.domain.exception.ResourceNotFoundException;
import com.forgeai.project.domain.model.DependencyType;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskDependency;
import com.forgeai.project.domain.repository.TaskDependencyRepository;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.infrastructure.outbox.OutboxService;
import com.forgeai.project.presentation.dto.TaskDependencyResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskDependencyApplicationService {

    private final TaskDependencyRepository dependencyRepository;
    private final TaskRepository taskRepository;
    private final TaskApplicationService taskApplicationService;
    private final OutboxService outboxService;

    @Autowired(required = false)
    private AuditService auditService;

    @Transactional
    public TaskDependencyResponse addDependency(
            UUID organizationId,
            UUID taskId,
            UUID userId,
            CreateTaskDependencyCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to manage dependencies");
        }
        if (command == null || command.targetTaskId() == null || command.dependencyType() == null) {
            throw new IllegalArgumentException("targetTaskId and dependencyType are required");
        }
        if (taskId.equals(command.targetTaskId())) {
            throw new IllegalArgumentException("A task cannot depend on itself");
        }

        Task sourceTask = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = taskApplicationService.resolveProject(organizationId, sourceTask.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        Task targetTask = taskRepository.findById(command.targetTaskId())
                .filter(t -> project.getId().equals(t.getProjectId()))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Target task not found in project: id=" + command.targetTaskId()));

        if (dependencyRepository.existsBySourceTaskIdAndTargetTaskIdAndDependencyType(
                taskId, command.targetTaskId(), command.dependencyType())) {
            throw new DuplicateResourceException("This task dependency already exists");
        }

        if (isBlockingRelation(command.dependencyType())) {
            validateNoBlockingCycle(project.getId(), taskId, command.targetTaskId(), command.dependencyType());
        }

        Instant now = Instant.now();
        TaskDependency dep = TaskDependency.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(project.getOrganizationId())
                .sourceTaskId(taskId)
                .targetTaskId(command.targetTaskId())
                .dependencyType(command.dependencyType())
                .createdBy(userId)
                .createdAt(now)
                .build();

        TaskDependency saved = dependencyRepository.save(dep);

        UUID effectiveOrgId = project.getOrganizationId() != null
                ? project.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");
        outboxService.publish(TaskLifecycleEvent.builder()
                .eventType("TASK_UPDATED")
                .taskId(sourceTask.getId())
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .taskKey(sourceTask.getTaskKey())
                .status(sourceTask.getStatus())
                .priority(sourceTask.getPriority())
                .boardRank(sourceTask.getBoardRank())
                .actorId(userId)
                .timestamp(now)
                .build(), "trace-dep-" + saved.getId());

        if (auditService != null) {
            auditService.recordEvent(
                    project.getOrganizationId(),
                    project.getWorkspaceId(),
                    userId.toString(),
                    "TASK_DEPENDENCY_ADDED",
                    "TASK_DEPENDENCY",
                    saved.getId().toString(),
                    "CREATE",
                    "SUCCESS",
                    Map.of(
                            "sourceTaskId", taskId.toString(),
                            "targetTaskId", command.targetTaskId().toString(),
                            "type", command.dependencyType().name()
                    )
            );
        }

        return TaskDependencyResponse.from(saved, sourceTask, targetTask);
    }

    @Transactional(readOnly = true)
    public List<TaskDependencyResponse> listDependencies(UUID organizationId, UUID taskId, UUID userId) {
        Task task = taskApplicationService.getTaskById(organizationId, taskId, userId);
        List<TaskDependency> deps = dependencyRepository.findAllByTaskId(taskId);
        if (deps.isEmpty()) {
            return List.of();
        }
        Set<UUID> relatedTaskIds = new LinkedHashSet<>();
        for (TaskDependency dep : deps) {
            relatedTaskIds.add(dep.getSourceTaskId());
            relatedTaskIds.add(dep.getTargetTaskId());
        }
        Map<UUID, Task> taskMap = new HashMap<>();
        for (Task t : taskRepository.findAllByIdInAndProjectId(relatedTaskIds, task.getProjectId())) {
            taskMap.put(t.getId(), t);
        }
        return deps.stream()
                .map(dep -> TaskDependencyResponse.from(dep, taskMap.get(dep.getSourceTaskId()), taskMap.get(dep.getTargetTaskId())))
                .toList();
    }

    @Transactional
    public void deleteDependency(UUID organizationId, UUID taskId, UUID dependencyId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to remove dependencies");
        }
        Task task = taskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found: id=" + taskId));
        Project project = taskApplicationService.resolveProject(organizationId, task.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        TaskDependency dep = dependencyRepository.findById(dependencyId)
                .filter(d -> project.getId().equals(d.getProjectId())
                        && (taskId.equals(d.getSourceTaskId()) || taskId.equals(d.getTargetTaskId())))
                .orElseThrow(() -> new ResourceNotFoundException("Dependency not found for task: id=" + dependencyId));

        dependencyRepository.deleteById(dep.getId());

        if (auditService != null) {
            auditService.recordEvent(
                    project.getOrganizationId(),
                    project.getWorkspaceId(),
                    userId.toString(),
                    "TASK_DEPENDENCY_REMOVED",
                    "TASK_DEPENDENCY",
                    dep.getId().toString(),
                    "DELETE",
                    "SUCCESS",
                    Map.of("taskId", taskId.toString(), "dependencyId", dep.getId().toString())
            );
        }
    }

    private boolean isBlockingRelation(DependencyType type) {
        return type == DependencyType.BLOCKS || type == DependencyType.BLOCKED_BY;
    }

    /**
     * Directed edge semantics: blocker -> blocked.
     * - A BLOCKS B => edge A -> B
     * - A BLOCKED_BY B => edge B -> A
     * Adding edge (u -> v) creates a cycle iff u is already reachable from v via existing edges.
     */
    private void validateNoBlockingCycle(UUID projectId, UUID sourceTaskId, UUID targetTaskId, DependencyType proposedType) {
        List<TaskDependency> existing = dependencyRepository.findAllByProjectId(projectId);
        Map<UUID, Set<UUID>> adjacency = new HashMap<>();
        for (TaskDependency dep : existing) {
            if (dep.getDependencyType() == DependencyType.BLOCKS) {
                adjacency.computeIfAbsent(dep.getSourceTaskId(), ignored -> new HashSet<>()).add(dep.getTargetTaskId());
            } else if (dep.getDependencyType() == DependencyType.BLOCKED_BY) {
                adjacency.computeIfAbsent(dep.getTargetTaskId(), ignored -> new HashSet<>()).add(dep.getSourceTaskId());
            }
        }

        UUID edgeFrom = proposedType == DependencyType.BLOCKS ? sourceTaskId : targetTaskId;
        UUID edgeTo = proposedType == DependencyType.BLOCKS ? targetTaskId : sourceTaskId;

        Deque<UUID> queue = new ArrayDeque<>();
        Set<UUID> visited = new HashSet<>();
        queue.add(edgeTo);
        visited.add(edgeTo);

        while (!queue.isEmpty()) {
            UUID current = queue.poll();
            if (current.equals(edgeFrom)) {
                throw new ResourceConflictException(
                        "Cannot add dependency because it creates a circular blocking dependency cycle");
            }
            for (UUID neighbor : adjacency.getOrDefault(current, Set.of())) {
                if (visited.add(neighbor)) {
                    queue.add(neighbor);
                }
            }
        }
    }
}
