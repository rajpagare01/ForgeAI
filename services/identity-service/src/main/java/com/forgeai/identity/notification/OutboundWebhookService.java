package com.forgeai.identity.notification;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.identity.application.port.out.WorkspaceRepository;
import com.forgeai.identity.application.service.AuthorizationService;
import com.forgeai.identity.domain.exception.AccessDeniedException;
import com.forgeai.identity.domain.exception.ResourceNotFoundException;
import com.forgeai.identity.domain.model.PermissionCode;
import com.forgeai.identity.domain.model.Workspace;
import com.forgeai.identity.domain.model.WorkspaceType;
import com.forgeai.identity.infrastructure.security.IamCryptoUtil;
import com.forgeai.identity.infrastructure.security.TokenEncryptor;
import com.forgeai.identity.notification.persistence.OutboundWebhookDeliveryJpaEntity;
import com.forgeai.identity.notification.persistence.OutboundWebhookJpaEntity;
import com.forgeai.identity.notification.persistence.SpringDataOutboundWebhookDeliveryRepository;
import com.forgeai.identity.notification.persistence.SpringDataOutboundWebhookRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Slf4j
@Service
public class OutboundWebhookService {

    private static final int MAX_ATTEMPTS = 3;
    private static final long INITIAL_BACKOFF_MS = 100L;

    private final SpringDataOutboundWebhookRepository webhookRepository;
    private final SpringDataOutboundWebhookDeliveryRepository deliveryRepository;
    private final WorkspaceRepository workspaceRepository;
    private final AuthorizationService authorizationService;
    private final TokenEncryptor tokenEncryptor;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final SsrfUrlValidator.DnsResolver dnsResolver;

    @Autowired
    public OutboundWebhookService(
            SpringDataOutboundWebhookRepository webhookRepository,
            SpringDataOutboundWebhookDeliveryRepository deliveryRepository,
            WorkspaceRepository workspaceRepository,
            AuthorizationService authorizationService,
            TokenEncryptor tokenEncryptor,
            ObjectMapper objectMapper) {
        this(webhookRepository, deliveryRepository, workspaceRepository, authorizationService, tokenEncryptor, objectMapper,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                java.net.InetAddress::getAllByName);
    }

    public OutboundWebhookService(
            SpringDataOutboundWebhookRepository webhookRepository,
            SpringDataOutboundWebhookDeliveryRepository deliveryRepository,
            WorkspaceRepository workspaceRepository,
            AuthorizationService authorizationService,
            TokenEncryptor tokenEncryptor,
            ObjectMapper objectMapper,
            HttpClient httpClient,
            SsrfUrlValidator.DnsResolver dnsResolver) {
        this.webhookRepository = webhookRepository;
        this.deliveryRepository = deliveryRepository;
        this.workspaceRepository = workspaceRepository;
        this.authorizationService = authorizationService;
        this.tokenEncryptor = tokenEncryptor;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.dnsResolver = dnsResolver;
    }

    public record OutboundWebhookView(
            UUID id,
            UUID workspaceId,
            UUID organizationId,
            String url,
            List<String> events,
            boolean active,
            Instant createdAt,
            String signingSecret
    ) {}

    public record WebhookDeliveryView(
            UUID id,
            UUID webhookId,
            String eventType,
            Integer statusCode,
            int attempts,
            String lastError,
            Instant deliveredAt
    ) {}

    @Transactional
    public OutboundWebhookView createWebhook(
            UUID actorUserId,
            UUID workspaceId,
            UUID organizationId,
            String url,
            List<String> events,
            Boolean active) {
        SsrfUrlValidator.validateExternalWebhookUrl(url, dnsResolver);
        Workspace targetWs = resolveAndAuthorizeWorkspace(actorUserId, workspaceId, organizationId, true);

        String rawSecret = "whsec_" + IamCryptoUtil.generateRandomUrlSafeToken(24);
        OutboundWebhookJpaEntity entity = OutboundWebhookJpaEntity.builder()
                .workspaceId(targetWs.getId())
                .organizationId(targetWs.getType() == WorkspaceType.ORGANIZATION ? targetWs.getOrganizationId() : null)
                .url(url.trim())
                .secretEncrypted(tokenEncryptor.encrypt(rawSecret))
                .eventsJson(writeEvents(events))
                .active(active == null || active)
                .createdAt(Instant.now())
                .build();

        OutboundWebhookJpaEntity saved = webhookRepository.save(entity);
        return toView(saved, rawSecret);
    }

    @Transactional(readOnly = true)
    public List<OutboundWebhookView> listWebhooks(UUID actorUserId, UUID workspaceId, UUID organizationId) {
        Workspace targetWs = resolveAndAuthorizeWorkspace(actorUserId, workspaceId, organizationId, false);
        List<OutboundWebhookJpaEntity> list = targetWs.getOrganizationId() != null
                ? webhookRepository.findByOrganizationIdOrderByCreatedAtDesc(targetWs.getOrganizationId())
                : webhookRepository.findByWorkspaceIdOrderByCreatedAtDesc(targetWs.getId());
        return list.stream().map(w -> toView(w, null)).toList();
    }

    @Transactional
    public OutboundWebhookView updateWebhook(
            UUID actorUserId,
            UUID webhookId,
            String url,
            List<String> events,
            Boolean active) {
        OutboundWebhookJpaEntity entity = webhookRepository.findById(webhookId)
                .orElseThrow(() -> new ResourceNotFoundException("Outbound webhook not found"));
        authorizeEntity(actorUserId, entity, true);

        if (url != null && !url.isBlank()) {
            SsrfUrlValidator.validateExternalWebhookUrl(url, dnsResolver);
            entity.setUrl(url.trim());
        }
        if (events != null) {
            entity.setEventsJson(writeEvents(events));
        }
        if (active != null) {
            entity.setActive(active);
        }
        return toView(webhookRepository.save(entity), null);
    }

    @Transactional
    public void deleteWebhook(UUID actorUserId, UUID webhookId) {
        OutboundWebhookJpaEntity entity = webhookRepository.findById(webhookId)
                .orElseThrow(() -> new ResourceNotFoundException("Outbound webhook not found"));
        authorizeEntity(actorUserId, entity, true);
        webhookRepository.delete(entity);
    }

    @Transactional(readOnly = true)
    public List<WebhookDeliveryView> listDeliveries(UUID actorUserId, UUID webhookId, int limit) {
        OutboundWebhookJpaEntity entity = webhookRepository.findById(webhookId)
                .orElseThrow(() -> new ResourceNotFoundException("Outbound webhook not found"));
        authorizeEntity(actorUserId, entity, false);
        int effectiveLimit = Math.max(1, Math.min(limit, 100));
        return deliveryRepository.findByWebhookIdOrderByDeliveredAtDesc(webhookId, PageRequest.of(0, effectiveLimit))
                .stream()
                .map(d -> new WebhookDeliveryView(
                        d.getId(), d.getWebhookId(), d.getEventType(), d.getStatusCode(),
                        d.getAttempts(), d.getLastError(), d.getDeliveredAt()))
                .toList();
    }

    public void dispatchEvent(UUID workspaceId, UUID organizationId, String eventType, Map<String, Object> payload) {
        List<OutboundWebhookJpaEntity> candidates;
        if (organizationId != null) {
            candidates = webhookRepository.findByOrganizationIdAndActiveTrue(organizationId);
        } else if (workspaceId != null) {
            candidates = webhookRepository.findByWorkspaceIdAndActiveTrue(workspaceId);
        } else {
            return;
        }
        if (candidates.isEmpty()) {
            return;
        }

        String jsonBody;
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("eventType", eventType);
            envelope.put("timestamp", Instant.now().toString());
            envelope.put("workspaceId", workspaceId);
            envelope.put("organizationId", organizationId);
            envelope.put("payload", payload != null ? payload : Map.of());
            jsonBody = objectMapper.writeValueAsString(envelope);
        } catch (Exception e) {
            log.warn("Failed to serialize outbound webhook event {}: {}", eventType, e.getMessage());
            return;
        }

        for (OutboundWebhookJpaEntity webhook : candidates) {
            List<String> subscribed = readEvents(webhook.getEventsJson());
            if (!subscribed.isEmpty() && !subscribed.contains("*") && !subscribed.contains(eventType)) {
                continue;
            }
            deliverWithBackoff(webhook, eventType, jsonBody);
        }
    }

    public boolean sendChatOpsCard(String webhookUrl, String channel, String title, String body, String linkPath) {
        if (webhookUrl == null || webhookUrl.isBlank()) {
            return false;
        }
        try {
            URI target = SsrfUrlValidator.validateExternalWebhookUrl(webhookUrl, dnsResolver);
            String safeTitle = title != null ? title : "ForgeAI Notification";
            String safeBody = body != null ? body : "";
            Map<String, Object> cardPayload;
            if ("TEAMS".equalsIgnoreCase(channel)) {
                cardPayload = Map.of(
                        "@type", "MessageCard",
                        "@context", "https://schema.org/extensions",
                        "summary", safeTitle,
                        "title", safeTitle,
                        "text", safeBody + (linkPath != null ? ("\n\nPath: `" + linkPath + "`") : "")
                );
            } else {
                cardPayload = Map.of(
                        "text", "*" + safeTitle + "*\n" + safeBody + (linkPath != null ? ("\n" + linkPath) : "")
                );
            }
            String json = objectMapper.writeValueAsString(cardPayload);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(target)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .timeout(Duration.ofSeconds(5))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300;
        } catch (Exception e) {
            log.warn("ChatOps {} webhook delivery skipped/failed: {}", channel, e.getMessage());
            return false;
        }
    }

    protected void deliverWithBackoff(OutboundWebhookJpaEntity webhook, String eventType, String jsonBody) {
        URI targetUri;
        try {
            // Re-validate DNS right before outbound request to prevent DNS rebinding / metadata access
            targetUri = SsrfUrlValidator.validateExternalWebhookUrl(webhook.getUrl(), dnsResolver);
        } catch (IllegalArgumentException ssrfEx) {
            deliveryRepository.save(OutboundWebhookDeliveryJpaEntity.builder()
                    .webhookId(webhook.getId())
                    .eventType(eventType)
                    .statusCode(0)
                    .attempts(1)
                    .lastError("Blocked by SSRF policy: " + ssrfEx.getMessage())
                    .deliveredAt(Instant.now())
                    .build());
            return;
        }

        String secret = tokenEncryptor.decrypt(webhook.getSecretEncrypted());
        String signature = computeHmacSha256(secret, jsonBody);

        Integer lastStatus = null;
        String lastError = null;
        int attemptsUsed = 0;

        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            attemptsUsed = attempt;
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(targetUri)
                        .header("Content-Type", "application/json")
                        .header("X-ForgeAI-Event", eventType)
                        .header("X-ForgeAI-Signature-256", signature)
                        .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                        .timeout(Duration.ofSeconds(5))
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                lastStatus = resp.statusCode();
                if (lastStatus >= 200 && lastStatus < 300) {
                    lastError = null;
                    break;
                }
                lastError = "HTTP " + lastStatus;
                if (lastStatus < 500 && lastStatus != 429) {
                    break;
                }
            } catch (Exception e) {
                lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }

            if (attempt < MAX_ATTEMPTS) {
                try {
                    Thread.sleep(INITIAL_BACKOFF_MS * (1L << (attempt - 1)));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }

        deliveryRepository.save(OutboundWebhookDeliveryJpaEntity.builder()
                .webhookId(webhook.getId())
                .eventType(eventType)
                .statusCode(lastStatus)
                .attempts(attemptsUsed)
                .lastError(lastError)
                .deliveredAt(Instant.now())
                .build());
    }

    public static String computeHmacSha256(String secret, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
            return "sha256=" + HexFormat.of().formatHex(raw);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC signing failed", e);
        }
    }

    private Workspace resolveAndAuthorizeWorkspace(UUID actorUserId, UUID workspaceId, UUID organizationId, boolean requireAdmin) {
        Workspace ws;
        if (workspaceId != null) {
            ws = workspaceRepository.findById(workspaceId)
                    .orElseThrow(() -> new ResourceNotFoundException("Workspace not found"));
            if (organizationId != null && !organizationId.equals(ws.getOrganizationId())) {
                throw new AccessDeniedException("Workspace does not match organization context");
            }
        } else if (organizationId != null) {
            ws = workspaceRepository.findByTypeAndOrganizationId(WorkspaceType.ORGANIZATION, organizationId)
                    .orElseThrow(() -> new ResourceNotFoundException("Organization workspace not found"));
        } else {
            ws = workspaceRepository.findByTypeAndOwnerUserId(WorkspaceType.PERSONAL, actorUserId)
                    .orElseThrow(() -> new ResourceNotFoundException("Personal workspace not found"));
        }

        if (ws.getType() == WorkspaceType.ORGANIZATION && ws.getOrganizationId() != null) {
            if (requireAdmin) {
                if (!authorizationService.hasOrganizationPermission(
                        actorUserId, ws.getOrganizationId(), PermissionCode.ORGANIZATION_UPDATE.getValue())) {
                    throw new AccessDeniedException("Organization administrator privileges required for webhooks");
                }
            } else if (authorizationService.getEffectiveOrganizationPermissions(actorUserId, ws.getOrganizationId()).isEmpty()) {
                throw new AccessDeniedException("Organization membership required");
            }
        } else if (!actorUserId.equals(ws.getOwnerUserId())) {
            throw new AccessDeniedException("Workspace access denied");
        }
        return ws;
    }

    private void authorizeEntity(UUID actorUserId, OutboundWebhookJpaEntity entity, boolean requireAdmin) {
        if (entity.getOrganizationId() != null) {
            if (requireAdmin) {
                if (!authorizationService.hasOrganizationPermission(
                        actorUserId, entity.getOrganizationId(), PermissionCode.ORGANIZATION_UPDATE.getValue())) {
                    throw new AccessDeniedException("Organization administrator privileges required");
                }
            } else if (authorizationService.getEffectiveOrganizationPermissions(actorUserId, entity.getOrganizationId()).isEmpty()) {
                throw new AccessDeniedException("Organization membership required");
            }
        } else {
            Workspace ws = workspaceRepository.findById(entity.getWorkspaceId())
                    .orElseThrow(() -> new ResourceNotFoundException("Workspace not found"));
            if (!actorUserId.equals(ws.getOwnerUserId())) {
                throw new AccessDeniedException("Workspace access denied");
            }
        }
    }

    private OutboundWebhookView toView(OutboundWebhookJpaEntity entity, String rawSecretOnce) {
        return new OutboundWebhookView(
                entity.getId(),
                entity.getWorkspaceId(),
                entity.getOrganizationId(),
                entity.getUrl(),
                readEvents(entity.getEventsJson()),
                entity.isActive(),
                entity.getCreatedAt(),
                rawSecretOnce
        );
    }

    private String writeEvents(List<String> events) {
        try {
            return objectMapper.writeValueAsString(events != null ? events : List.of());
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<String> readEvents(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
