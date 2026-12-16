package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.Sprint;
import com.forgeai.project.domain.model.SprintStatus;
import com.forgeai.project.domain.repository.SprintRepository;
import com.forgeai.project.infrastructure.persistence.entity.SprintJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataSprintRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class SprintRepositoryAdapter implements SprintRepository {

    private final SpringDataSprintRepository springDataRepository;

    @Override
    public Sprint save(Sprint sprint) {
        SprintJpaEntity saved;
        if (sprint.getId() != null) {
            Optional<SprintJpaEntity> existingOpt = springDataRepository.findById(sprint.getId());
            if (existingOpt.isPresent()) {
                SprintJpaEntity existing = existingOpt.get();
                existing.setName(sprint.getName());
                existing.setGoal(sprint.getGoal());
                existing.setStatus(sprint.getStatus() != null ? sprint.getStatus() : SprintStatus.PLANNED);
                existing.setStartDate(sprint.getStartDate());
                existing.setEndDate(sprint.getEndDate());
                existing.setCompletedAt(sprint.getCompletedAt());
                existing.setUpdatedAt(sprint.getUpdatedAt() != null ? sprint.getUpdatedAt() : Instant.now());
                saved = springDataRepository.saveAndFlush(existing);
                return EntityDomainMapper.toDomain(saved);
            }
        }
        saved = springDataRepository.saveAndFlush(EntityDomainMapper.toEntity(sprint));
        return EntityDomainMapper.toDomain(saved);
    }

    @Override
    public Optional<Sprint> findById(UUID id) {
        return springDataRepository.findById(id).map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Sprint> findByProjectIdAndStatus(UUID projectId, SprintStatus status) {
        return springDataRepository.findByProjectIdAndStatus(projectId, status).map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<Sprint> findAllByProjectId(UUID projectId) {
        return springDataRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }
}
