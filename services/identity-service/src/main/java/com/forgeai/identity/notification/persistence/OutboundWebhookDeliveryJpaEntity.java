package com.forgeai.identity.notification.persistence;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbound_webhook_deliveries")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OutboundWebhookDeliveryJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "webhook_id", nullable = false)
    private UUID webhookId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "status_code")
    private Integer statusCode;

    @Column(name = "attempts", nullable = false)
    @Builder.Default
    private int attempts = 1;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "delivered_at", nullable = false)
    private Instant deliveredAt;

    @PrePersist
    public void prePersist() {
        if (deliveredAt == null) {
            deliveredAt = Instant.now();
        }
    }
}
