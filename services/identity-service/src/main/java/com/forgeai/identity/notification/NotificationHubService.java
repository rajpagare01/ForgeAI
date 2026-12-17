package com.forgeai.identity.notification;

import com.forgeai.identity.application.port.out.OrganizationMembershipRepository;
import com.forgeai.identity.application.port.out.WorkspaceRepository;
import com.forgeai.identity.domain.exception.AccessDeniedException;
import com.forgeai.identity.domain.exception.ResourceNotFoundException;
import com.forgeai.identity.domain.model.MembershipStatus;
import com.forgeai.identity.domain.model.Workspace;
import com.forgeai.identity.domain.model.WorkspaceType;
import com.forgeai.identity.notification.persistence.NotificationJpaEntity;
import com.forgeai.identity.notification.persistence.NotificationPreferenceJpaEntity;
import com.forgeai.identity.notification.persistence.SpringDataNotificationPreferenceRepository;
import com.forgeai.identity.notification.persistence.SpringDataNotificationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
public class NotificationHubService {

    private static final Set<String> VALID_CHANNELS = Set.of("IN_APP", "EMAIL", "SLACK", "TEAMS");

    private final SpringDataNotificationRepository notificationRepository;
    private final SpringDataNotificationPreferenceRepository preferenceRepository;
    private final WorkspaceRepository workspaceRepository;
    private final OrganizationMembershipRepository membershipRepository;
    private final NotificationStreamService streamService;
    private final OutboundWebhookService outboundWebhookService;
    private final boolean smtpEnabled;

    @Autowired
    public NotificationHubService(
            SpringDataNotificationRepository notificationRepository,
            SpringDataNotificationPreferenceRepository preferenceRepository,
            WorkspaceRepository workspaceRepository,
            OrganizationMembershipRepository membershipRepository,
            NotificationStreamService streamService,
            OutboundWebhookService outboundWebhookService,
            @Value("${forgeai.smtp.enabled:false}") boolean smtpEnabled) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.workspaceRepository = workspaceRepository;
        this.membershipRepository = membershipRepository;
        this.streamService = streamService;
        this.outboundWebhookService = outboundWebhookService;
        this.smtpEnabled = smtpEnabled;
    }

    public record NotificationView(
            UUID id,
            UUID workspaceId,
            UUID organizationId,
            UUID userId,
            String category,
            String title,
            String body,
            String entityType,
            String entityId,
            String linkPath,
            Instant readAt,
            Instant createdAt
    ) {}

    public record NotificationListResponse(
            List<NotificationView> items,
            long unreadCount
    ) {}

    public record PreferenceInput(
            String channel,
            String eventType,
            boolean enabled,
            String webhookUrl
    ) {}

    public record PreferenceView(
            UUID id,
            String channel,
            String eventType,
            boolean enabled,
            String webhookUrl,
            Instant updatedAt
    ) {}

    @Transactional(readOnly = true)
    public NotificationListResponse listNotifications(
            UUID userId,
            UUID workspaceId,
            boolean unreadOnly,
            int limit) {
        int effectiveLimit = Math.max(1, Math.min(limit, 100));
        PageRequest page = PageRequest.of(0, effectiveLimit);
        List<NotificationJpaEntity> entities;
        long unread;
        if (workspaceId != null) {
            entities = unreadOnly
                    ? notificationRepository.findByUserIdAndWorkspaceIdAndReadAtIsNullOrderByCreatedAtDesc(userId, workspaceId, page)
                    : notificationRepository.findByUserIdAndWorkspaceIdOrderByCreatedAtDesc(userId, workspaceId, page);
            unread = notificationRepository.countByUserIdAndWorkspaceIdAndReadAtIsNull(userId, workspaceId);
        } else {
            entities = unreadOnly
                    ? notificationRepository.findByUserIdAndReadAtIsNullOrderByCreatedAtDesc(userId, page)
                    : notificationRepository.findByUserIdOrderByCreatedAtDesc(userId, page);
            unread = notificationRepository.countByUserIdAndReadAtIsNull(userId);
        }
        return new NotificationListResponse(entities.stream().map(this::toView).toList(), unread);
    }

    @Transactional
    public NotificationView markRead(UUID userId, UUID notificationId) {
        NotificationJpaEntity entity = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));
        if (!userId.equals(entity.getUserId())) {
            throw new AccessDeniedException("Cannot modify another user's notification");
        }
        if (entity.getReadAt() == null) {
            entity.setReadAt(Instant.now());
            entity = notificationRepository.save(entity);
        }
        NotificationView view = toView(entity);
        long unread = notificationRepository.countByUserIdAndReadAtIsNull(userId);
        streamService.publishToUser(userId, "unread-count", Map.of("unreadCount", unread));
        return view;
    }

    @Transactional
    public int markAllRead(UUID userId, UUID workspaceId) {
        Instant now = Instant.now();
        int updated = workspaceId != null
                ? notificationRepository.markAllReadByUserIdAndWorkspaceId(userId, workspaceId, now)
                : notificationRepository.markAllReadByUserId(userId, now);
        long unread = notificationRepository.countByUserIdAndReadAtIsNull(userId);
        streamService.publishToUser(userId, "unread-count", Map.of("unreadCount", unread));
        return updated;
    }

    @Transactional(readOnly = true)
    public List<PreferenceView> getPreferences(UUID userId) {
        return preferenceRepository.findByUserId(userId).stream()
                .map(p -> new PreferenceView(p.getId(), p.getChannel(), p.getEventType(), p.isEnabled(), p.getWebhookUrl(), p.getUpdatedAt()))
                .toList();
    }

    @Transactional
    public List<PreferenceView> updatePreferences(UUID userId, List<PreferenceInput> inputs) {
        if (inputs == null) {
            return getPreferences(userId);
        }
        for (PreferenceInput input : inputs) {
            if (input.channel() == null || input.eventType() == null || input.eventType().isBlank()) {
                throw new IllegalArgumentException("channel and eventType are required");
            }
            String channel = input.channel().trim().toUpperCase(Locale.ROOT);
            if (!VALID_CHANNELS.contains(channel)) {
                throw new IllegalArgumentException("Invalid notification channel: " + channel);
            }
            String eventType = input.eventType().trim().toUpperCase(Locale.ROOT);
            String webhookUrl = input.webhookUrl() != null && !input.webhookUrl().isBlank()
                    ? input.webhookUrl().trim()
                    : null;
            if (webhookUrl != null && ("SLACK".equals(channel) || "TEAMS".equals(channel))) {
                SsrfUrlValidator.validateExternalWebhookUrl(webhookUrl);
            }
            NotificationPreferenceJpaEntity pref = preferenceRepository
                    .findByUserIdAndChannelAndEventType(userId, channel, eventType)
                    .orElseGet(() -> NotificationPreferenceJpaEntity.builder()
                            .userId(userId)
                            .channel(channel)
                            .eventType(eventType)
                            .build());
            pref.setEnabled(input.enabled());
            pref.setWebhookUrl(webhookUrl);
            pref.setUpdatedAt(Instant.now());
            preferenceRepository.save(pref);
        }
        return getPreferences(userId);
    }

    @Transactional
    public NotificationView notifyUser(
            UUID recipientUserId,
            UUID workspaceId,
            UUID organizationId,
            String category,
            String eventType,
            String title,
            String body,
            String entityType,
            String entityId,
            String linkPath) {
        if (recipientUserId == null) {
            return null;
        }
        UUID effectiveWsId = resolveEffectiveWorkspaceId(recipientUserId, workspaceId, organizationId);
        List<NotificationPreferenceJpaEntity> prefs = preferenceRepository.findByUserId(recipientUserId);

        boolean inAppEnabled = isChannelEnabled(prefs, "IN_APP", eventType, true);
        NotificationView savedView = null;
        if (inAppEnabled) {
            NotificationJpaEntity saved = notificationRepository.save(NotificationJpaEntity.builder()
                    .workspaceId(effectiveWsId)
                    .organizationId(organizationId)
                    .userId(recipientUserId)
                    .category(category != null ? category : "SYSTEM")
                    .title(truncate(title, 255))
                    .body(body != null ? body : "")
                    .entityType(entityType)
                    .entityId(entityId)
                    .linkPath(linkPath)
                    .createdAt(Instant.now())
                    .build());
            savedView = toView(saved);
            streamService.publishToUser(recipientUserId, "notification", savedView);
            long unread = notificationRepository.countByUserIdAndReadAtIsNull(recipientUserId);
            streamService.publishToUser(recipientUserId, "unread-count", Map.of("unreadCount", unread));
        }

        // Dispatch ChatOps Slack/Teams preferences if enabled + configured
        for (String chatChannel : List.of("SLACK", "TEAMS")) {
            findMatchingPref(prefs, chatChannel, eventType).ifPresent(pref -> {
                if (pref.isEnabled() && pref.getWebhookUrl() != null && !pref.getWebhookUrl().isBlank()) {
                    outboundWebhookService.sendChatOpsCard(pref.getWebhookUrl(), chatChannel, title, body, linkPath);
                }
            });
        }

        if (isChannelEnabled(prefs, "EMAIL", eventType, false)) {
            if (!smtpEnabled) {
                log.debug("SMTP disabled; skipped email notification for user {} event {}", recipientUserId, eventType);
            }
        }
        return savedView;
    }

    @Transactional(readOnly = true)
    public List<UUID> resolveOrgOrWorkspaceRecipients(UUID workspaceId, UUID organizationId) {
        if (organizationId != null) {
            List<UUID> memberIds = membershipRepository.findByOrganizationId(organizationId).stream()
                    .filter(m -> m.getStatus() == MembershipStatus.ACTIVE && m.getUserId() != null)
                    .map(m -> m.getUserId())
                    .distinct()
                    .toList();
            if (!memberIds.isEmpty()) {
                return memberIds;
            }
        }
        if (workspaceId != null) {
            return workspaceRepository.findById(workspaceId)
                    .map(ws -> List.of(ws.getOwnerUserId()))
                    .orElse(List.of());
        }
        return List.of();
    }

    private UUID resolveEffectiveWorkspaceId(UUID userId, UUID workspaceId, UUID organizationId) {
        if (workspaceId != null) {
            return workspaceId;
        }
        if (organizationId != null) {
            return workspaceRepository.findByTypeAndOrganizationId(WorkspaceType.ORGANIZATION, organizationId)
                    .map(Workspace::getId)
                    .orElse(organizationId);
        }
        return workspaceRepository.findByTypeAndOwnerUserId(WorkspaceType.PERSONAL, userId)
                .map(Workspace::getId)
                .orElse(userId);
    }

    private boolean isChannelEnabled(List<NotificationPreferenceJpaEntity> prefs, String channel, String eventType, boolean defaultVal) {
        return findMatchingPref(prefs, channel, eventType)
                .map(NotificationPreferenceJpaEntity::isEnabled)
                .orElse(defaultVal);
    }

    private Optional<NotificationPreferenceJpaEntity> findMatchingPref(
            List<NotificationPreferenceJpaEntity> prefs, String channel, String eventType) {
        return prefs.stream()
                .filter(p -> channel.equalsIgnoreCase(p.getChannel())
                        && (eventType.equalsIgnoreCase(p.getEventType()) || "*".equals(p.getEventType())))
                .findFirst();
    }

    private NotificationView toView(NotificationJpaEntity entity) {
        return new NotificationView(
                entity.getId(),
                entity.getWorkspaceId(),
                entity.getOrganizationId(),
                entity.getUserId(),
                entity.getCategory(),
                entity.getTitle(),
                entity.getBody(),
                entity.getEntityType(),
                entity.getEntityId(),
                entity.getLinkPath(),
                entity.getReadAt(),
                entity.getCreatedAt()
        );
    }

    private String truncate(String s, int max) {
        if (s == null) return "Notification";
        return s.length() > max ? s.substring(0, max) : s;
    }
}
