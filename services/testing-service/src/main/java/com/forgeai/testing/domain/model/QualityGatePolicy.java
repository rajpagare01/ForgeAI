package com.forgeai.testing.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QualityGatePolicy {
    private UUID id;
    private UUID workspaceId;
    private UUID organizationId;
    private String scope;
    private UUID projectId;
    private String name;
    private BigDecimal minPassRatePct;
    private BigDecimal minLineCoveragePct;
    private BigDecimal maxCoverageDropPct;
    @Builder.Default
    private boolean failOnNewRegressions = true;
    @Builder.Default
    private boolean ignoreQuarantinedFlaky = true;
    @Builder.Default
    private boolean active = true;
    private Instant createdAt;
    private Instant updatedAt;
}
