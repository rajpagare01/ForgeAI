package com.forgeai.project.application.service;

import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskActivityLog;
import com.forgeai.project.domain.repository.TaskActivityLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class TaskActivityService {

    private final TaskActivityLogRepository activityLogRepository;

    public void recordEntry(
            Task task,
            UUID actorId,
            String action,
            String fieldName,
            Object oldValue,
            Object newValue) {
        if (task == null || task.getId() == null || actorId == null) {
            return;
        }
        TaskActivityLog entry = TaskActivityLog.builder()
                .taskId(task.getId())
                .projectId(task.getProjectId())
                .workspaceId(task.getWorkspaceId())
                .organizationId(task.getOrganizationId())
                .actorId(actorId)
                .action(action)
                .fieldName(fieldName)
                .oldValue(stringify(oldValue))
                .newValue(stringify(newValue))
                .createdAt(Instant.now())
                .build();
        activityLogRepository.save(entry);
    }

    public void recordTaskDiffs(Task before, Task after, UUID actorId, String defaultAction) {
        if (before == null || after == null || actorId == null) {
            return;
        }
        List<TaskActivityLog> diffs = new ArrayList<>();
        Instant now = Instant.now();

        diff(diffs, after, actorId, "FIELD_UPDATED", "title", before.getTitle(), after.getTitle(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "description", before.getDescription(), after.getDescription(), now);
        diff(diffs, after, actorId, "STATUS_CHANGED", "status", before.getStatus(), after.getStatus(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "priority", before.getPriority(), after.getPriority(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "taskType", before.getTaskType(), after.getTaskType(), now);
        diff(diffs, after, actorId, "ASSIGNED", "assigneeId", before.getAssigneeId(), after.getAssigneeId(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "sprintId", before.getSprintId(), after.getSprintId(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "milestoneId", before.getMilestoneId(), after.getMilestoneId(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "parentTaskId", before.getParentTaskId(), after.getParentTaskId(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "requirementId", before.getRequirementId(), after.getRequirementId(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "startDate", before.getStartDate(), after.getStartDate(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "dueDate", before.getDueDate(), after.getDueDate(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "storyPoints", before.getStoryPoints(), after.getStoryPoints(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "estimatedHours", before.getEstimatedHours(), after.getEstimatedHours(), now);
        diff(diffs, after, actorId, "FIELD_UPDATED", "loggedHours", before.getLoggedHours(), after.getLoggedHours(), now);
        diff(diffs, after, actorId, defaultAction != null ? defaultAction : "REORDERED",
                "boardRank", before.getBoardRank(), after.getBoardRank(), now);

        if (!diffs.isEmpty()) {
            activityLogRepository.saveAll(diffs);
        }
    }

    public List<TaskActivityLog> findByTaskId(UUID taskId) {
        return activityLogRepository.findAllByTaskId(taskId);
    }

    public static Task snapshot(Task t) {
        if (t == null) return null;
        return Task.builder()
                .id(t.getId())
                .projectId(t.getProjectId())
                .workspaceId(t.getWorkspaceId())
                .organizationId(t.getOrganizationId())
                .requirementId(t.getRequirementId())
                .sprintId(t.getSprintId())
                .milestoneId(t.getMilestoneId())
                .parentTaskId(t.getParentTaskId())
                .taskKey(t.getTaskKey())
                .title(t.getTitle())
                .description(t.getDescription())
                .status(t.getStatus())
                .priority(t.getPriority())
                .taskType(t.getTaskType())
                .startDate(t.getStartDate())
                .dueDate(t.getDueDate())
                .storyPoints(t.getStoryPoints())
                .estimatedHours(t.getEstimatedHours())
                .loggedHours(t.getLoggedHours())
                .boardRank(t.getBoardRank())
                .assigneeId(t.getAssigneeId())
                .reporterId(t.getReporterId())
                .build();
    }

    private void diff(
            List<TaskActivityLog> diffs,
            Task after,
            UUID actorId,
            String action,
            String fieldName,
            Object oldVal,
            Object newVal,
            Instant now) {
        String oldStr = stringify(oldVal);
        String newStr = stringify(newVal);
        if (!Objects.equals(oldStr, newStr)) {
            diffs.add(TaskActivityLog.builder()
                    .taskId(after.getId())
                    .projectId(after.getProjectId())
                    .workspaceId(after.getWorkspaceId())
                    .organizationId(after.getOrganizationId())
                    .actorId(actorId)
                    .action(action)
                    .fieldName(fieldName)
                    .oldValue(oldStr)
                    .newValue(newStr)
                    .createdAt(now)
                    .build());
        }
    }

    private String stringify(Object val) {
        return val == null ? null : String.valueOf(val);
    }
}
