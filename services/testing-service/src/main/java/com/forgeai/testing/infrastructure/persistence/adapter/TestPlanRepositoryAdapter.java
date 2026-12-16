package com.forgeai.testing.infrastructure.persistence.adapter;

import com.forgeai.testing.domain.model.TestPlan;
import com.forgeai.testing.domain.repository.TestPlanRepository;
import com.forgeai.testing.infrastructure.persistence.entity.TestPlanJpaEntity;
import com.forgeai.testing.infrastructure.persistence.mapper.TestingEntityDomainMapper;
import com.forgeai.testing.infrastructure.persistence.repository.SpringDataTestPlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TestPlanRepositoryAdapter implements TestPlanRepository {

    private final SpringDataTestPlanRepository jpaRepository;
    private final TestingEntityDomainMapper mapper;

    @Override
    public TestPlan save(TestPlan plan) {
        if (plan.getId() != null) {
            Optional<TestPlanJpaEntity> existingOpt = jpaRepository.findById(plan.getId());
            if (existingOpt.isPresent()) {
                TestPlanJpaEntity entity = existingOpt.get();
                entity.setName(plan.getName());
                entity.setDescription(plan.getDescription());
                entity.setTargetRelease(plan.getTargetRelease());
                entity.setProjectId(plan.getProjectId());
                if (plan.getStatus() != null) entity.setStatus(plan.getStatus().name());
                if (plan.getSuiteIds() != null) entity.setSuiteIds(new LinkedHashSet<>(plan.getSuiteIds()));
                entity.setDeletedAt(plan.getDeletedAt());
                entity.setUpdatedAt(Instant.now());
                return mapper.toDomain(jpaRepository.saveAndFlush(entity));
            }
        }
        return mapper.toDomain(jpaRepository.saveAndFlush(mapper.toEntity(plan)));
    }

    @Override
    public Optional<TestPlan> findByIdAndWorkspaceIdAndDeletedAtIsNull(UUID id, UUID workspaceId) {
        return jpaRepository.findByIdAndWorkspaceIdAndDeletedAtIsNull(id, workspaceId).map(mapper::toDomain);
    }

    @Override
    public List<TestPlan> findAllByWorkspaceIdAndDeletedAtIsNull(UUID workspaceId) {
        return jpaRepository.findAllByWorkspaceIdAndDeletedAtIsNullOrderByCreatedAtDesc(workspaceId).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<TestPlan> findAllByWorkspaceIdAndProjectIdAndDeletedAtIsNull(UUID workspaceId, UUID projectId) {
        return jpaRepository.findAllByWorkspaceIdAndProjectIdAndDeletedAtIsNullOrderByCreatedAtDesc(workspaceId, projectId).stream()
                .map(mapper::toDomain)
                .toList();
    }
}
