package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.Milestone;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MilestoneRepository {
    Milestone save(Milestone milestone);
    Optional<Milestone> findById(UUID id);
    List<Milestone> findAllByProjectId(UUID projectId);
}
