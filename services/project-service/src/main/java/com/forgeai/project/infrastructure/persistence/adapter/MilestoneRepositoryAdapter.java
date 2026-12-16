package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.Milestone;
import com.forgeai.project.domain.model.MilestoneStatus;
import com.forgeai.project.domain.repository.MilestoneRepository;
import com.forgeai.project.infrastructure.persistence.entity.MilestoneJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataMilestoneRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class MilestoneRepositoryAdapter implements MilestoneRepository {

    private final SpringDataMilestoneRepository springDataRepository;

    @Override
    public Milestone save(Milestone milestone) {
        if (milestone.getId() != null) {
            Optional<MilestoneJpaEntity> existingOpt = springDataRepository.findById(milestone.getId());
            if (existingOpt.isPresent()) {
                MilestoneJpaEntity existing = existingOpt.get();
                existing.setTitle(milestone.getTitle());
                existing.setDescription(milestone.getDescription());
                existing.setTargetDate(milestone.getTargetDate());
                existing.setStatus(milestone.getStatus() != null ? milestone.getStatus() : MilestoneStatus.OPEN);
                existing.setUpdatedAt(milestone.getUpdatedAt() != null ? milestone.getUpdatedAt() : Instant.now());
                return EntityDomainMapper.toDomain(springDataRepository.saveAndFlush(existing));
            }
        }
        return EntityDomainMapper.toDomain(springDataRepository.saveAndFlush(EntityDomainMapper.toEntity(milestone)));
    }

    @Override
    public Optional<Milestone> findById(UUID id) {
        return springDataRepository.findById(id).map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<Milestone> findAllByProjectId(UUID projectId) {
        return springDataRepository.findAllByProjectIdOrderByTargetDateAscCreatedAtAsc(projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }
}
