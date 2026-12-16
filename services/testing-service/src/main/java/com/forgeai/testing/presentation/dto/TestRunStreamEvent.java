package com.forgeai.testing.presentation.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record TestRunStreamEvent(
        String eventType,
        UUID workspaceId,
        UUID testRunId,
        UUID repositoryId,
        String status,
        Map<String, Object> payload,
        Instant occurredAt
) {}
