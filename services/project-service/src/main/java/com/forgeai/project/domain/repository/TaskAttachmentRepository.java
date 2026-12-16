package com.forgeai.project.domain.repository;

import com.forgeai.project.domain.model.TaskAttachment;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskAttachmentRepository {
    TaskAttachment save(TaskAttachment attachment);
    Optional<TaskAttachment> findById(UUID id);
    List<TaskAttachment> findAllByTaskId(UUID taskId);
    void deleteById(UUID id);
}
