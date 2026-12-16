package com.forgeai.project.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateLabelCommand(
        @NotBlank(message = "Label name is required")
        @Size(max = 64, message = "Label name cannot exceed 64 characters")
        String name,

        @Size(max = 16, message = "Color cannot exceed 16 characters")
        @Pattern(regexp = "^#[0-9a-fA-F]{3,8}$", message = "Color must be a hex code like #3b82f6")
        String color
) {
}
