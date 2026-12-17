package com.forgeai.identity.notification.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SpringDataNotificationRepository extends JpaRepository<NotificationJpaEntity, UUID> {

    List<NotificationJpaEntity> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    List<NotificationJpaEntity> findByUserIdAndReadAtIsNullOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    List<NotificationJpaEntity> findByUserIdAndWorkspaceIdOrderByCreatedAtDesc(UUID userId, UUID workspaceId, Pageable pageable);

    List<NotificationJpaEntity> findByUserIdAndWorkspaceIdAndReadAtIsNullOrderByCreatedAtDesc(UUID userId, UUID workspaceId, Pageable pageable);

    long countByUserIdAndReadAtIsNull(UUID userId);

    long countByUserIdAndWorkspaceIdAndReadAtIsNull(UUID userId, UUID workspaceId);

    @Modifying
    @Query("UPDATE NotificationJpaEntity n SET n.readAt = :now WHERE n.userId = :userId AND n.readAt IS NULL")
    int markAllReadByUserId(@Param("userId") UUID userId, @Param("now") Instant now);

    @Modifying
    @Query("UPDATE NotificationJpaEntity n SET n.readAt = :now WHERE n.userId = :userId AND n.workspaceId = :workspaceId AND n.readAt IS NULL")
    int markAllReadByUserIdAndWorkspaceId(@Param("userId") UUID userId, @Param("workspaceId") UUID workspaceId, @Param("now") Instant now);

    void deleteByOrganizationId(UUID organizationId);
}
