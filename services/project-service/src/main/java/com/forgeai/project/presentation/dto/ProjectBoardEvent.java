package com.forgeai.project.presentation.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ProjectBoardEvent(
        String eventType,
        UUID projectId,
        UUID entityId,
        String taskKey,
        String status,
        UUID actorId,
        Map<String, Object> payload,
        Instant timestamp
) {
}
