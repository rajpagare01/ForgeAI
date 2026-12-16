package com.forgeai.project.application.command;

import java.util.UUID;

public record CompleteSprintCommand(
        UUID nextSprintId
) {
}
