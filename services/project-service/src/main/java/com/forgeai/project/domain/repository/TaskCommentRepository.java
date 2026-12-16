package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.TaskComment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskCommentRepository {
    TaskComment save(TaskComment comment);
    Optional<TaskComment> findById(UUID id);
    List<TaskComment> findActiveByTaskId(UUID taskId);
}
