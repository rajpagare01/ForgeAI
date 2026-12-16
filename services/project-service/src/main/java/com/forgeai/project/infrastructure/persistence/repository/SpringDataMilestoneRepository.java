package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.MilestoneJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataMilestoneRepository extends JpaRepository<MilestoneJpaEntity, UUID> {
    List<MilestoneJpaEntity> findAllByProjectIdOrderByTargetDateAscCreatedAtAsc(UUID projectId);
}
