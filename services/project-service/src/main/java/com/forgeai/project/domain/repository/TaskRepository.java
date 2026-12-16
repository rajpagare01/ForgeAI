package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskStatus;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface TaskRepository {
    record SubtaskCount(int total, int done) {}
    Task save(Task task);
    List<Task> saveAll(Collection<Task> tasks);
    Optional<Task> findById(UUID id);
    Optional<Task> findByIdAndOrganizationId(UUID id, UUID organizationId);
    Optional<Task> findByProjectIdAndTaskKey(UUID projectId, String taskKey);
    Optional<Task> findByOrganizationIdAndTaskKey(UUID organizationId, String taskKey);
    Optional<Task> findByOrganizationIdAndTaskKeyIgnoreCase(UUID organizationId, String taskKey);
    Optional<Task> findByWorkspaceIdAndTaskKeyIgnoreCase(UUID workspaceId, String taskKey);
    List<Task> findAllByIdInAndProjectId(Collection<UUID> ids, UUID projectId);
    List<Task> findAllByTaskKeyIgnoreCase(String taskKey);
    List<Task> findAllByOrganizationIdAndProjectId(UUID organizationId, UUID projectId);
    List<Task> findAllByOrganizationIdAndProjectIdIn(UUID organizationId, Collection<UUID> projectIds);
    List<Task> findAllByOrganizationIdAndProjectIdAndStatus(UUID organizationId, UUID projectId, TaskStatus status);
    List<Task> findAllByProjectId(UUID projectId);
    List<Task> findAllByProjectIdIn(Collection<UUID> projectIds);
    List<Task> findAllByProjectIdAndStatus(UUID projectId, TaskStatus status);
    List<Task> findAllByOrganizationIdAndAssigneeId(UUID organizationId, UUID assigneeId);
    List<Task> findAllByProjectIdAndSprintId(UUID projectId, UUID sprintId);
    List<Task> findAllByProjectIdAndSprintIdIn(UUID projectId, Collection<UUID> sprintIds);
    List<Task> findAllByProjectIdAndParentTaskId(UUID projectId, UUID parentTaskId);
    Map<UUID, SubtaskCount> findSubtaskCountsByParentIds(UUID projectId, Collection<UUID> parentIds);
    TaskPage searchTasks(TaskSearchCriteria criteria);
    long countActiveByProjectIdAndStatus(UUID projectId, TaskStatus status);
    boolean existsByProjectIdAndTaskKey(UUID projectId, String taskKey);
}
