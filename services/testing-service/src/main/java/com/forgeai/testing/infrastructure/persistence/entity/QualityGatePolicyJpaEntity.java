package com.forgeai.testing.infrastructure.persistence.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "quality_gate_policies", indexes = {
        @Index(name = "idx_qg_ws_active", columnList = "workspace_id, active")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QualityGatePolicyJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(name = "scope", nullable = false, length = 32)
    @Builder.Default
    private String scope = "ORGANIZATION";

    @Column(name = "project_id")
    private UUID projectId;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "min_pass_rate_pct", precision = 5, scale = 2)
    private BigDecimal minPassRatePct;

    @Column(name = "min_line_coverage_pct", precision = 5, scale = 2)
    private BigDecimal minLineCoveragePct;

    @Column(name = "max_coverage_drop_pct", precision = 5, scale = 2)
    private BigDecimal maxCoverageDropPct;

    @Column(name = "fail_on_new_regressions", nullable = false)
    @Builder.Default
    private Boolean failOnNewRegressions = true;

    @Column(name = "ignore_quarantined_flaky", nullable = false)
    @Builder.Default
    private Boolean ignoreQuarantinedFlaky = true;

    @Column(name = "active", nullable = false)
    @Builder.Default
    private Boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    public void prePersist() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (failOnNewRegressions == null) failOnNewRegressions = true;
        if (ignoreQuarantinedFlaky == null) ignoreQuarantinedFlaky = true;
        if (active == null) active = true;
        if (scope == null) scope = organizationId != null ? "ORGANIZATION" : "PERSONAL";
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = Instant.now();
    }
}
