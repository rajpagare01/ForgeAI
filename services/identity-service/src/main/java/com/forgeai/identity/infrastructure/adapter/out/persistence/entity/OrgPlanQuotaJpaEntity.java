package com.forgeai.identity.infrastructure.adapter.out.persistence.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "org_plan_quotas")
@Getter
@Setter
public class OrgPlanQuotaJpaEntity {

    @Id
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    @Column(name = "plan_tier", nullable = false, length = 24)
    private String planTier = "FREE";

    @Column(name = "ai_rpm_limit", nullable = false)
    private Integer aiRpmLimit = 60;

    @Column(name = "ai_daily_token_limit", nullable = false)
    private Long aiDailyTokenLimit = 100_000L;

    @Column(name = "gateway_rpm_limit", nullable = false)
    private Integer gatewayRpmLimit = 300;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    public void touch() {
        updatedAt = Instant.now();
    }
}
