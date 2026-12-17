package com.forgeai.sourcecontrol.infrastructure.persistence.repository;

import com.forgeai.sourcecontrol.infrastructure.persistence.entity.PrCheckRunJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SpringDataPrCheckRunRepository extends JpaRepository<PrCheckRunJpaEntity, UUID> {
    List<PrCheckRunJpaEntity> findByRepositoryIdAndPullRequestNumberOrderBySyncedAtDesc(UUID repositoryId, Integer pullRequestNumber);
    void deleteByOrganizationId(UUID organizationId);
}
