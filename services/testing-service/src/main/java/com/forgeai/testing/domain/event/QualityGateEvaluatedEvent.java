package com.forgeai.testing.domain.event;

import com.forgeai.testing.domain.model.QualityGateStatus;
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
public class QualityGateEvaluatedEvent implements DomainEvent {
    private UUID testRunId;
    private UUID organizationId;
    private UUID workspaceId;
    private String scope;
    private UUID policyId;
    private String policyName;
    private QualityGateStatus status;
    private BigDecimal effectivePassRatePct;
    private BigDecimal lineCoveragePct;
    private Integer violationCount;

    @Builder.Default
    private Instant timestamp = Instant.now();

    @Override
    public String getEventType() {
        return "QUALITY_GATE_EVALUATED";
    }

    @Override
    public String getAggregateType() {
        return "TEST_RUN";
    }

    @Override
    public String getAggregateId() {
        return testRunId != null ? testRunId.toString() : "";
    }
}
