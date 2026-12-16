package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.ProjectWorkflowColumn;
import com.forgeai.project.domain.model.TaskStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectWorkflowColumnRepository {
    List<ProjectWorkflowColumn> saveAll(List<ProjectWorkflowColumn> columns);
    List<ProjectWorkflowColumn> findAllByProjectId(UUID projectId);
    Optional<ProjectWorkflowColumn> findByProjectIdAndStatusKey(UUID projectId, TaskStatus statusKey);
}
