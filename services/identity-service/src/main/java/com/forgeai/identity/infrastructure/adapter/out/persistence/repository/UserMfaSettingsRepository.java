package com.forgeai.identity.infrastructure.adapter.out.persistence.repository;

import com.forgeai.identity.infrastructure.adapter.out.persistence.entity.UserMfaSettingsJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface UserMfaSettingsRepository extends JpaRepository<UserMfaSettingsJpaEntity, UUID> {
}
