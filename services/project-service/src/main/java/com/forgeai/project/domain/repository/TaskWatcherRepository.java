package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.TaskWatcher;

import java.util.List;
import java.util.UUID;

public interface TaskWatcherRepository {
    TaskWatcher save(TaskWatcher watcher);
    List<TaskWatcher> findAllByTaskId(UUID taskId);
    boolean existsByTaskIdAndUserId(UUID taskId, UUID userId);
    void deleteByTaskIdAndUserId(UUID taskId, UUID userId);
}
