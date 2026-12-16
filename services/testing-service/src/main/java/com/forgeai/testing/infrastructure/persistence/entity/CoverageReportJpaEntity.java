package com.forgeai.testing.infrastructure.persistence.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "coverage_reports", indexes = {
        @Index(name = "idx_cov_ws_repo_created", columnList = "workspace_id, repository_id, created_at"),
        @Index(name = "idx_cov_ws_run", columnList = "workspace_id, test_run_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CoverageReportJpaEntity {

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

    @Column(name = "test_run_id", nullable = false)
    private UUID testRunId;

    @Column(name = "repository_id", nullable = false)
    private UUID repositoryId;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.CHAR)
    @Column(name = "commit_sha", nullable = false, length = 40)
    private String commitSha;

    @Column(name = "branch", length = 255)
    private String branch;

    @Column(name = "format", nullable = false, length = 32)
    private String format;

    @Column(name = "line_coverage_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal lineCoveragePct = BigDecimal.ZERO;

    @Column(name = "branch_coverage_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal branchCoveragePct = BigDecimal.ZERO;

    @Column(name = "method_coverage_pct", nullable = false, precision = 5, scale = 2)
    @Builder.Default
    private BigDecimal methodCoveragePct = BigDecimal.ZERO;

    @Column(name = "lines_covered", nullable = false)
    @Builder.Default
    private Integer linesCovered = 0;

    @Column(name = "lines_total", nullable = false)
    @Builder.Default
    private Integer linesTotal = 0;

    @Column(name = "file_breakdown_json", columnDefinition = "TEXT")
    @Builder.Default
    private String fileBreakdownJson = "[]";

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    public void prePersist() {
        if (createdAt == null) createdAt = Instant.now();
        if (fileBreakdownJson == null) fileBreakdownJson = "[]";
        if (scope == null) scope = organizationId != null ? "ORGANIZATION" : "PERSONAL";
    }
}
