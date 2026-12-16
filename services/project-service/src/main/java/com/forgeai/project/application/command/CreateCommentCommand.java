package com.forgeai.project.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCommentCommand(
        @NotBlank(message = "Comment body is required")
        @Size(max = 10000, message = "Comment cannot exceed 10000 characters")
        String body
) {
}
