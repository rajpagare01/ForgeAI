package com.forgeai.testing.infrastructure.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.application.service.TestingTenantPurgeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class TestingIdentityEventListener {

    private final ObjectMapper objectMapper;
    private final TestingTenantPurgeService purgeService;

    @RabbitListener(queues = RabbitMqConfig.TESTING_IDENTITY_QUEUE)
    public void onIdentityEvent(Message message) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        try {
            JsonNode root = objectMapper.readTree(body);
            String eventType = root.path("eventType").asText("");
            if (!"ORGANIZATION_PURGED".equalsIgnoreCase(eventType)) {
                return;
            }
            JsonNode payload = root.hasNonNull("payload") ? root.path("payload") : root;
            String rawOrg = payload.path("organizationId").asText("");
            if (rawOrg.isBlank()) {
                return;
            }
            String rawActor = payload.path("actorUserId").asText(null);
            UUID actorId = (rawActor != null && !rawActor.isBlank()) ? UUID.fromString(rawActor) : null;
            purgeService.purgeOrganization(UUID.fromString(rawOrg), actorId);
        } catch (Exception e) {
            log.error("[Testing Identity Listener] Failed processing identity event: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to process identity event in testing-service", e);
        }
    }
}
