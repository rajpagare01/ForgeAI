package com.forgeai.identity.api.controller;

import com.forgeai.identity.infrastructure.security.AuthPrincipalResolver;
import com.forgeai.identity.notification.NotificationHubService;
import com.forgeai.identity.notification.NotificationStreamService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationHubService notificationHubService;
    private final NotificationStreamService notificationStreamService;

    public record UpdatePreferencesRequest(List<NotificationHubService.PreferenceInput> preferences) {}

    @GetMapping
    public ResponseEntity<NotificationHubService.NotificationListResponse> listNotifications(
            Authentication authentication,
            @RequestHeader(value = "X-Workspace-Id", required = false) UUID headerWorkspaceId,
            @RequestParam(required = false) UUID workspaceId,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "50") int limit) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        UUID effectiveWs = workspaceId != null ? workspaceId : headerWorkspaceId;
        return ResponseEntity.ok(notificationHubService.listNotifications(userId, effectiveWs, unreadOnly, limit));
    }

    @PatchMapping("/{notificationId}/read")
    public ResponseEntity<NotificationHubService.NotificationView> markRead(
            Authentication authentication,
            @PathVariable UUID notificationId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(notificationHubService.markRead(userId, notificationId));
    }

    @PostMapping("/read-all")
    public ResponseEntity<Map<String, Object>> markAllRead(
            Authentication authentication,
            @RequestHeader(value = "X-Workspace-Id", required = false) UUID headerWorkspaceId,
            @RequestParam(required = false) UUID workspaceId) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        UUID effectiveWs = workspaceId != null ? workspaceId : headerWorkspaceId;
        int count = notificationHubService.markAllRead(userId, effectiveWs);
        return ResponseEntity.ok(Map.of("markedRead", count));
    }

    @GetMapping("/preferences")
    public ResponseEntity<List<NotificationHubService.PreferenceView>> getPreferences(Authentication authentication) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(notificationHubService.getPreferences(userId));
    }

    @PutMapping("/preferences")
    public ResponseEntity<List<NotificationHubService.PreferenceView>> updatePreferences(
            Authentication authentication,
            @Valid @RequestBody UpdatePreferencesRequest request) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return ResponseEntity.ok(notificationHubService.updatePreferences(userId, request.preferences()));
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamNotifications(Authentication authentication) {
        UUID userId = AuthPrincipalResolver.resolveUserId(authentication);
        return notificationStreamService.subscribe(userId);
    }
}
