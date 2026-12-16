package com.forgeai.project.application.command;

import com.forgeai.project.domain.model.TaskStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UpdateWorkflowCommand(
        @NotEmpty(message = "Workflow columns are required")
        List<@Valid WorkflowColumnInput> columns
) {
    public record WorkflowColumnInput(
            @NotNull(message = "statusKey is required")
            TaskStatus statusKey,

            @NotBlank(message = "displayName is required")
            @Size(max = 64, message = "displayName cannot exceed 64 characters")
            String displayName,

            @Min(value = 0, message = "position must be >= 0")
            int position,

            @Min(value = 1, message = "wipLimit must be >= 1 when set")
            Integer wipLimit,

            Boolean isTerminal
    ) {
    }
}
