package com.forgeai.identity.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataOutboundWebhookRepository extends JpaRepository<OutboundWebhookJpaEntity, UUID> {
    List<OutboundWebhookJpaEntity> findByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId);
    List<OutboundWebhookJpaEntity> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);
    List<OutboundWebhookJpaEntity> findByWorkspaceIdAndActiveTrue(UUID workspaceId);
    List<OutboundWebhookJpaEntity> findByOrganizationIdAndActiveTrue(UUID organizationId);
    void deleteByOrganizationId(UUID organizationId);
}
