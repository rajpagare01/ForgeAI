package com.forgeai.project.application.command;

import java.util.UUID;

/**
 * Command for assigning, reassigning, or unassigning a task.
 * A null assigneeId explicitly unassigns the task.
 */
public record AssignTaskCommand(
        UUID assigneeId,
        Integer version
) {
    public AssignTaskCommand(UUID assigneeId) {
        this(assigneeId, null);
    }
}
