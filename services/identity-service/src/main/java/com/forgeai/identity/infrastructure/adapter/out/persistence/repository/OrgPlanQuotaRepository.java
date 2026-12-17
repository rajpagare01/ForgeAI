package com.forgeai.identity.infrastructure.adapter.out.persistence.repository;

import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.OrgPlanQuotaJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OrgPlanQuotaRepository extends JpaRepository<OrgPlanQuotaJpaEntity, UUID> {
    void deleteByOrganizationId(UUID organizationId);
}
