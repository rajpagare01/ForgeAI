package com.forgeai.testing.infrastructure.persistence.adapter;

import com.forgeai.testing.domain.model.TestSuite;
import com.forgeai.testing.domain.repository.TestSuiteRepository;
import com.forgeai.testing.infrastructure.persistence.entity.TestSuiteJpaEntity;
import com.forgeai.testing.infrastructure.persistence.mapper.TestingEntityDomainMapper;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataTestSuiteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TestSuiteRepositoryAdapter implements TestSuiteRepository {

    private final SpringDataTestSuiteRepository jpaRepository;
    private final TestingEntityDomainMapper mapper;

    @Override
    public TestSuite save(TestSuite suite) {
        if (suite.getId() != null) {
            Optional<TestSuiteJpaEntity> existingOpt = jpaRepository.findById(suite.getId());
            if (existingOpt.isPresent()) {
                TestSuiteJpaEntity entity = existingOpt.get();
                entity.setName(suite.getName());
                entity.setFramework(suite.getFramework() != null ? suite.getFramework() : entity.getFramework());
                entity.setDescription(suite.getDescription());
                entity.setTagsJson(mapper.writeTags(suite.getTags()));
                if (suite.getPriority() != null) entity.setPriority(suite.getPriority());
                if (suite.getExecutionType() != null) entity.setExecutionType(suite.getExecutionType());
                entity.setDeletedAt(suite.getDeletedAt());
                entity.setUpdatedAt(Instant.now());
                return mapper.toDomain(jpaRepository.saveAndFlush(entity));
            }
        }
        TestSuiteJpaEntity entity = mapper.toEntity(suite);
        return mapper.toDomain(jpaRepository.saveAndFlush(entity));
    }

    @Override
    public Optional<TestSuite> findByIdAndOrganizationId(UUID id, UUID organizationId) {
        return jpaRepository.findByIdAndOrganizationId(id, organizationId).map(mapper::toDomain);
    }

    @Override
    public Optional<TestSuite> findByIdAndWorkspaceId(UUID id, UUID workspaceId) {
        return jpaRepository.findByIdAndWorkspaceId(id, workspaceId).map(mapper::toDomain);
    }

    @Override
    public Optional<TestSuite> findActiveByIdAndWorkspaceId(UUID id, UUID workspaceId) {
        return jpaRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(id, workspaceId).map(mapper::toDomain);
    }

    @Override
    public List<TestSuite> findAllActiveByWorkspaceId(UUID workspaceId) {
        return jpaRepository.findAllByWorkspaceIdAndDeletedAtIsNull(workspaceId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestSuite> findAllActiveByWorkspaceIdAndRepositoryId(UUID workspaceId, UUID repositoryId) {
        return jpaRepository.findAllByWorkspaceIdAndRepositoryIdAndDeletedAtIsNull(workspaceId, repositoryId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestSuite> findAllByIdInAndWorkspaceId(Collection<UUID> ids, UUID workspaceId) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return jpaRepository.findAllByIdInAndWorkspaceIdAndDeletedAtIsNull(ids, workspaceId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public Optional<TestSuite> findByOrganizationIdAndRepositoryIdAndName(UUID organizationId, UUID repositoryId, String name) {
        return jpaRepository.findByOrganizationIdAndRepositoryIdAndNameAndDeletedAtIsNull(organizationId, repositoryId, name)
                .map(mapper::toDomain);
    }

    @Override
    public Optional<TestSuite> findByWorkspaceIdAndRepositoryIdAndName(UUID workspaceId, UUID repositoryId, String name) {
        return jpaRepository.findByWorkspaceIdAndRepositoryIdAndNameAndDeletedAtIsNull(workspaceId, repositoryId, name)
                .map(mapper::toDomain);
    }
}
