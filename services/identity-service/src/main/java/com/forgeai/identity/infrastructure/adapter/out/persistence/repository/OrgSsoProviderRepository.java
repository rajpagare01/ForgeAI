package com.forgeai.identity.infrastructure.adapter.out.persistence.repository;

import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.OrgSsoProviderJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrgSsoProviderRepository extends JpaRepository<OrgSsoProviderJpaEntity, UUID> {
    List<OrgSsoProviderJpaEntity> findByOrganizationIdOrderByCreatedAtDesc(UUID organizationId);
    Optional<OrgSsoProviderJpaEntity> findFirstByDomainHintIgnoreCaseAndEnabledTrue(String domainHint);
    void deleteByOrganizationId(UUID organizationId);
}
