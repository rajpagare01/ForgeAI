package com.forgeai.testing.infrastructure.persistence.adapter;

import com.forgeai.testing.domain.model.TestCase;
import com.forgeai.testing.domain.repository.TestCaseRepository;
import com.forgeai.testing.infrastructure.persistence.entity.TestCaseJpaEntity;
import com.forgeai.testing.infrastructure.persistence.mapper.TestingEntityDomainMapper;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataTestCaseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TestCaseRepositoryAdapter implements TestCaseRepository {

    private final SpringDataTestCaseRepository jpaRepository;
    private final TestingEntityDomainMapper mapper;

    @Override
    public TestCase save(TestCase testCase) {
        if (testCase.getId() != null) {
            Optional<TestCaseJpaEntity> existingOpt = jpaRepository.findById(testCase.getId());
            if (existingOpt.isPresent()) {
                TestCaseJpaEntity entity = existingOpt.get();
                entity.setName(testCase.getName());
                entity.setClassname(testCase.getClassname());
                entity.setRequirementKey(testCase.getRequirementKey());
                entity.setDescription(testCase.getDescription());
                entity.setTagsJson(mapper.writeTags(testCase.getTags()));
                if (testCase.getPriority() != null) entity.setPriority(testCase.getPriority());
                if (testCase.getExecutionType() != null) entity.setExecutionType(testCase.getExecutionType());
                entity.setStepsJson(mapper.writeSteps(testCase.getSteps()));
                entity.setExpectedResult(testCase.getExpectedResult());
                entity.setDeletedAt(testCase.getDeletedAt());
                entity.setUpdatedAt(Instant.now());
                return mapper.toDomain(jpaRepository.saveAndFlush(entity));
            }
        }
        TestCaseJpaEntity entity = mapper.toEntity(testCase);
        return mapper.toDomain(jpaRepository.saveAndFlush(entity));
    }

    @Override
    public Optional<TestCase> findByIdAndOrganizationId(UUID id, UUID organizationId) {
        return jpaRepository.findByIdAndOrganizationId(id, organizationId).map(mapper::toDomain);
    }

    @Override
    public Optional<TestCase> findByIdAndWorkspaceId(UUID id, UUID workspaceId) {
        return jpaRepository.findByIdAndWorkspaceId(id, workspaceId).map(mapper::toDomain);
    }

    @Override
    public Optional<TestCase> findActiveByIdAndWorkspaceId(UUID id, UUID workspaceId) {
        return jpaRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(id, workspaceId).map(mapper::toDomain);
    }

    @Override
    public List<TestCase> findAllByIdInAndWorkspaceId(Collection<UUID> ids, UUID workspaceId) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return jpaRepository.findAllByIdInAndWorkspaceId(ids, workspaceId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public Optional<TestCase> findBySuiteIdAndNameAndClassname(UUID suiteId, String name, String classname) {
        return jpaRepository.findBySuiteIdAndNameAndClassnameAndDeletedAtIsNull(suiteId, name, classname)
                .map(mapper::toDomain);
    }

    @Override
    public List<TestCase> findAllBySuiteId(UUID suiteId) {
        return jpaRepository.findAllBySuiteIdAndDeletedAtIsNull(suiteId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestCase> findAllActiveByWorkspaceId(UUID workspaceId) {
        return jpaRepository.findAllByWorkspaceIdAndDeletedAtIsNull(workspaceId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestCase> findAllActiveBySuiteIdAndWorkspaceId(UUID suiteId, UUID workspaceId) {
        return jpaRepository.findAllBySuiteIdAndWorkspaceIdAndDeletedAtIsNull(suiteId, workspaceId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestCase> findAllActiveBySuiteIdInAndWorkspaceId(Collection<UUID> suiteIds, UUID workspaceId) {
        if (suiteIds == null || suiteIds.isEmpty()) {
            return List.of();
        }
        return jpaRepository.findAllBySuiteIdInAndWorkspaceIdAndDeletedAtIsNull(suiteIds, workspaceId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestCase> findAllByOrganizationIdAndRequirementKey(UUID organizationId, String requirementKey) {
        return jpaRepository.findAllByOrganizationIdAndRequirementKeyAndDeletedAtIsNull(organizationId, requirementKey).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestCase> findAllByWorkspaceIdAndRequirementKey(UUID workspaceId, String requirementKey) {
        return jpaRepository.findAllByWorkspaceIdAndRequirementKeyAndDeletedAtIsNull(workspaceId, requirementKey).stream()
                .map(mapper::toDomain)
                .toList();
    }
}
