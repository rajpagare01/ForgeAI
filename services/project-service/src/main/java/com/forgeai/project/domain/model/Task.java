package com.forgeai.project.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Task {
    private UUID id;
    private UUID projectId;
    private UUID workspaceId;
    private UUID organizationId;
    private UUID requirementId;
    private UUID sprintId;
    private UUID milestoneId;
    private UUID parentTaskId;
    private String taskKey; // e.g. TASK-101
    private String title;
    private String description;
    private TaskStatus status;
    private TaskPriority priority;
    @Builder.Default
    private TaskType taskType = TaskType.TASK;
    private Instant startDate;
    private Instant dueDate;
    private Integer storyPoints;
    private BigDecimal estimatedHours;
    @Builder.Default
    private BigDecimal loggedHours = BigDecimal.ZERO;
    @Builder.Default
    private String boardRank = "m";
    private UUID assigneeId;
    private UUID reporterId;
    private Integer version;
    private Instant deletedAt;
    private Instant archivedAt;
    private Instant createdAt;
    private Instant updatedAt;
    private List<ProjectLabel> labels;
    private String wipWarning;
}
