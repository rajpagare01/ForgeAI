package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.ProjectLabel;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectLabelRepository {
    ProjectLabel save(ProjectLabel label);
    Optional<ProjectLabel> findById(UUID id);
    Optional<ProjectLabel> findByProjectIdAndNameIgnoreCase(UUID projectId, String name);
    List<ProjectLabel> findAllByProjectId(UUID projectId);
    List<ProjectLabel> findAllByProjectIdAndIdIn(UUID projectId, Collection<UUID> ids);
    void deleteById(UUID id);
}
