package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.domain.model.CodeLinkType;
import com.forgeai.project.infrastructure.persistence.entity.CodeLinkJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataCodeLinkRepository extends JpaRepository<CodeLinkJpaEntity, UUID> {
    Optional<CodeLinkJpaEntity> findByIdAndOrganizationId(UUID id, UUID organizationId);
    List<CodeLinkJpaEntity> findAllByOrganizationIdAndTaskId(UUID organizationId, UUID taskId);
    List<CodeLinkJpaEntity> findAllByOrganizationIdAndTaskIdIn(UUID organizationId, Collection<UUID> taskIds);
    List<CodeLinkJpaEntity> findAllByTaskId(UUID taskId);
    List<CodeLinkJpaEntity> findAllByTaskIdIn(Collection<UUID> taskIds);
    List<CodeLinkJpaEntity> findAllByLinkTypeAndExternalRef(CodeLinkType linkType, String externalRef);
    boolean existsByTaskIdAndLinkTypeAndExternalRef(UUID taskId, CodeLinkType linkType, String externalRef);
    boolean existsByTaskIdAndLinkTypeAndExternalRefAndRepositoryId(UUID taskId, CodeLinkType linkType, String externalRef, UUID repositoryId);
}

