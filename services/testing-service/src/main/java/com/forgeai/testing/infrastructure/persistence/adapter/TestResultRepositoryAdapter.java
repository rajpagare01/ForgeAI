package com.forgeai.testing.infrastructure.persistence.adapter;

import com.forgeai.testing.domain.model.TestResult;
import com.forgeai.testing.domain.repository.TestResultRepository;
import com.forgeai.testing.infrastructure.persistence.batch.JdbcBatchTestResultRepository;
import com.forgeai.testing.infrastructure.persistence.entity.TestResultJpaEntity;
import com.forgeai.testing.infrastructure.persistence.mapper.TestingEntityDomainMapper;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataTestResultRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TestResultRepositoryAdapter implements TestResultRepository {

    private final SpringDataTestResultRepository jpaRepository;
    private final JdbcBatchTestResultRepository jdbcBatchRepository;
    private final TestingEntityDomainMapper mapper;

    @Override
    public TestResult save(TestResult result) {
        TestResultJpaEntity entity = mapper.toEntity(result);
        return mapper.toDomain(jpaRepository.saveAndFlush(entity));
    }

    @Override
    public List<TestResult> saveAll(List<TestResult> results) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        return jdbcBatchRepository.batchInsert(results, 500);
    }

    @Override
    public List<TestResult> findAllByOrganizationIdAndTestRunId(UUID organizationId, UUID testRunId) {
        return jpaRepository.findAllByOrganizationIdAndTestRunId(organizationId, testRunId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestResult> findAllByWorkspaceIdAndTestRunId(UUID workspaceId, UUID testRunId) {
        return jpaRepository.findAllByWorkspaceIdAndTestRunId(workspaceId, testRunId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public Optional<TestResult> findByWorkspaceIdAndTestRunIdAndTestCaseId(UUID workspaceId, UUID testRunId, UUID testCaseId) {
        return jpaRepository.findByWorkspaceIdAndTestRunIdAndTestCaseId(workspaceId, testRunId, testCaseId)
                .map(mapper::toDomain);
    }

    @Override
    public List<TestResult> findAllByOrganizationIdAndTestCaseId(UUID organizationId, UUID testCaseId) {
        return jpaRepository.findAllByOrganizationIdAndTestCaseId(organizationId, testCaseId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestResult> findAllByWorkspaceIdAndTestCaseId(UUID workspaceId, UUID testCaseId) {
        return jpaRepository.findAllByWorkspaceIdAndTestCaseId(workspaceId, testCaseId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestResult> findAllByWorkspaceId(UUID workspaceId) {
        return jpaRepository.findAllByWorkspaceId(workspaceId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public int deleteByWorkspaceIdAndCreatedAtBefore(UUID workspaceId, Instant cutoff) {
        return jpaRepository.deleteByWorkspaceIdAndCreatedAtBefore(workspaceId, cutoff);
    }
}
