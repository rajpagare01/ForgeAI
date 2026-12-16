package com.forgeai.testing.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CoverageReport {
    private UUID id;
    private UUID workspaceId;
    private UUID organizationId;
    private String scope;
    private UUID testRunId;
    private UUID repositoryId;
    private String commitSha;
    private String branch;
    private CoverageFormat format;
    private BigDecimal lineCoveragePct;
    private BigDecimal branchCoveragePct;
    private BigDecimal methodCoveragePct;
    private Integer linesCovered;
    private Integer linesTotal;
    private List<CoverageFileEntry> fileBreakdown;
    private Instant createdAt;
}
