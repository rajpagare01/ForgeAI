package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.Sprint;
import com.forgeai.project.domain.model.SprintStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SprintRepository {
    Sprint save(Sprint sprint);
    Optional<Sprint> findById(UUID id);
    Optional<Sprint> findByProjectIdAndStatus(UUID projectId, SprintStatus status);
    List<Sprint> findAllByProjectId(UUID projectId);
}
