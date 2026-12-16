package com.forgeai.testing.infrastructure.persistence.adapter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.testing.domain.model.CoverageFileEntry;
import com.forgeai.testing.domain.model.CoverageFormat;
import com.forgeai.testing.domain.model.CoverageReport;
import com.forgeai.testing.domain.repository.CoverageReportRepository;
import com.forgeai.testing.infrastructure.persistence.entity.CoverageReportJpaEntity;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataCoverageReportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CoverageReportRepositoryAdapter implements CoverageReportRepository {

    private static final TypeReference<List<CoverageFileEntry>> FILE_LIST_TYPE = new TypeReference<>() {};
    private final SpringDataCoverageReportRepository jpaRepository;
    private final ObjectMapper objectMapper;

    @Override
    public CoverageReport save(CoverageReport report) {
        String breakdownJson = "[]";
        if (report.getFileBreakdown() != null) {
            try {
                breakdownJson = objectMapper.writeValueAsString(report.getFileBreakdown());
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Failed to serialize coverage breakdown", e);
            }
        }
        CoverageReportJpaEntity entity = CoverageReportJpaEntity.builder()
                .id(report.getId())
                .workspaceId(report.getWorkspaceId())
                .organizationId(report.getOrganizationId())
                .scope(report.getScope() != null ? report.getScope()
                        : (report.getOrganizationId() != null ? "ORGANIZATION" : "PERSONAL"))
                .testRunId(report.getTestRunId())
                .repositoryId(report.getRepositoryId())
                .commitSha(report.getCommitSha() != null ? report.getCommitSha().trim() : null)
                .branch(report.getBranch())
                .format(report.getFormat().name())
                .lineCoveragePct(report.getLineCoveragePct())
                .branchCoveragePct(report.getBranchCoveragePct())
                .methodCoveragePct(report.getMethodCoveragePct())
                .linesCovered(report.getLinesCovered())
                .linesTotal(report.getLinesTotal())
                .fileBreakdownJson(breakdownJson)
                .createdAt(report.getCreatedAt())
                .build();
        return toDomain(jpaRepository.saveAndFlush(entity));
    }

    @Override
    public Optional<CoverageReport> findLatestByWorkspaceIdAndTestRunId(UUID workspaceId, UUID testRunId) {
        return jpaRepository.findFirstByWorkspaceIdAndTestRunIdOrderByCreatedAtDesc(workspaceId, testRunId)
                .map(this::toDomain);
    }

    @Override
    public List<CoverageReport> findAllByWorkspaceIdAndTestRunId(UUID workspaceId, UUID testRunId) {
        return jpaRepository.findAllByWorkspaceIdAndTestRunIdOrderByCreatedAtDesc(workspaceId, testRunId).stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public List<CoverageReport> findAllByWorkspaceIdAndRepositoryIdOrderByCreatedAtDesc(UUID workspaceId, UUID repositoryId) {
        return jpaRepository.findAllByWorkspaceIdAndRepositoryIdOrderByCreatedAtDesc(workspaceId, repositoryId).stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public List<CoverageReport> findAllByWorkspaceIdOrderByCreatedAtDesc(UUID workspaceId) {
        return jpaRepository.findAllByWorkspaceIdOrderByCreatedAtDesc(workspaceId).stream()
                .map(this::toDomain)
                .toList();
    }

    private CoverageReport toDomain(CoverageReportJpaEntity e) {
        List<CoverageFileEntry> files = Collections.emptyList();
        if (e.getFileBreakdownJson() != null && !e.getFileBreakdownJson().isBlank()) {
            try {
                files = objectMapper.readValue(e.getFileBreakdownJson(), FILE_LIST_TYPE);
            } catch (JsonProcessingException ignored) {}
        }
        return CoverageReport.builder()
                .id(e.getId())
                .workspaceId(e.getWorkspaceId())
                .organizationId(e.getOrganizationId())
                .scope(e.getScope())
                .testRunId(e.getTestRunId())
                .repositoryId(e.getRepositoryId())
                .commitSha(e.getCommitSha() != null ? e.getCommitSha().trim() : null)
                .branch(e.getBranch())
                .format(CoverageFormat.valueOf(e.getFormat()))
                .lineCoveragePct(e.getLineCoveragePct())
                .branchCoveragePct(e.getBranchCoveragePct())
                .methodCoveragePct(e.getMethodCoveragePct())
                .linesCovered(e.getLinesCovered())
                .linesTotal(e.getLinesTotal())
                .fileBreakdown(files)
                .createdAt(e.getCreatedAt())
                .build();
    }
}
