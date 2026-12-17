package com.forgeai.sourcecontrol.infrastructure.persistence.repository;

import com.forgeai.sourcecontrol.infrastructure.persistence.entity.RepositoryGovernanceRuleJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface SpringDataRepositoryGovernanceRuleRepository extends JpaRepository<RepositoryGovernanceRuleJpaEntity, UUID> {
    void deleteByOrganizationId(UUID organizationId);
}
