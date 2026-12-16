package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.TaskActivityLog;

import java.util.List;
import java.util.UUID;

public interface TaskActivityLogRepository {
    TaskActivityLog save(TaskActivityLog entry);
    List<TaskActivityLog> saveAll(List<TaskActivityLog> entries);
    List<TaskActivityLog> findAllByTaskId(UUID taskId);
    List<TaskActivityLog> findAllByProjectId(UUID projectId);
}
