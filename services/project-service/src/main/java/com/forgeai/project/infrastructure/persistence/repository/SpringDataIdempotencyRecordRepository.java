package com.forgeai.project.infrastructure.persistence.repository;

import com.forgeai.project.infrastructure.persistence.entity.IdempotencyRecordJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SpringDataIdempotencyRecordRepository extends JpaRepository<IdempotencyRecordJpaEntity, UUID> {
    Optional<IdempotencyRecordJpaEntity> findByScopeKeyAndOperationAndIdempotencyKey(
            String scopeKey,
            String operation,
            String idempotencyKey
    );
}
