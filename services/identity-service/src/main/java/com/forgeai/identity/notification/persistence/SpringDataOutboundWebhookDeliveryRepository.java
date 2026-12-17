package com.forgeai.identity.notification.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataOutboundWebhookDeliveryRepository extends JpaRepository<OutboundWebhookDeliveryJpaEntity, UUID> {
    List<OutboundWebhookDeliveryJpaEntity> findByWebhookIdOrderByDeliveredAtDesc(UUID webhookId, Pageable pageable);
}
