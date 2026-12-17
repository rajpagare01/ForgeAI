package com.forgeai.identity.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataNotificationPreferenceRepository extends JpaRepository<NotificationPreferenceJpaEntity, UUID> {
    List<NotificationPreferenceJpaEntity> findByUserId(UUID userId);
    Optional<NotificationPreferenceJpaEntity> findByUserIdAndChannelAndEventType(UUID userId, String channel, String eventType);
}
