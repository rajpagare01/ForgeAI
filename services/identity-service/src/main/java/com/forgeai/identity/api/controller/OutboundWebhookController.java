package com.forgeai.identity.api.controller;

import com.forgeai.identity.infrastructure.security.AuthPrincipalResolver;
import com.forgeai.identity.notification.OutboundWebhookService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/webhooks/outbound")
@RequiredArgsConstructor
public class OutboundWebhookController {

    private final OutboundWebhookService outboundWebhookService;

    public record CreateWebhookRequest(
            @NotBlank String url,
            List<String> events,
            Boolean active,
            UUID workspaceId,
            UUID organizationId
    ) {}

    public record UpdateWebhookRequest(
            String url,
            List<String> events,
            Boolean active
    ) {}

    @PostMapping
    public ResponseEntity<OutboundWebhookService.OutboundWebhookView> create(
            Authentication authentication,
            @RequestHeader(value = "X-Workspace-Id", required = false) UUID headerWsId,
            @RequestHeader(value = "X-Org-Id", required = false) UUID headerOrgId,
            @Valid @RequestBody CreateWebhookRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        UUID wsId = request.workspaceId() != null ? request.workspaceId() : headerWsId;
        UUID orgId = request.organizationId() != null ? request.organizationId() : headerOrgId;
        return ResponseEntity.status(HttpStatus.CREATED).body(
                outboundWebhookService.createWebhook(userId, wsId, orgId, request.url(), request.events(), request.active()));
    }

    @GetMapping
    public ResponseEntity<List<OutboundWebhookService.OutboundWebhookView>> list(
            Authentication authentication,
            @RequestHeader(value = "X-Workspace-Id", required = false) UUID headerWsId,
            @RequestHeader(value = "X-Org-Id", required = false) UUID headerOrgId,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(required = false) UUID organizationId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        UUID wsId = workspaceId != null ? workspaceId : headerWsId;
        UUID orgId = organizationId != null ? organizationId : headerOrgId;
        return ResponseEntity.ok(outboundWebhookService.listWebhooks(userId, wsId, orgId));
    }

    @PatchMapping("/{webhookId}")
    public ResponseEntity<OutboundWebhookService.OutboundWebhookView> update(
            Authentication authentication,
            @PathVariable UUID webhookId,
            @Valid @RequestBody UpdateWebhookRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(
                outboundWebhookService.updateWebhook(userId, webhookId, request.url(), request.events(), request.active()));
    }

    @DeleteMapping("/{webhookId}")
    public ResponseEntity<Void> delete(
            Authentication authentication,
            @PathVariable UUID webhookId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        outboundWebhookService.deleteWebhook(userId, webhookId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{webhookId}/deliveries")
    public ResponseEntity<List<OutboundWebhookService.WebhookDeliveryView>> listDeliveries(
            Authentication authentication,
            @PathVariable UUID webhookId,
            @RequestParam(defaultValue = "25") int limit) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(outboundWebhookService.listDeliveries(userId, webhookId, limit));
    }
}
