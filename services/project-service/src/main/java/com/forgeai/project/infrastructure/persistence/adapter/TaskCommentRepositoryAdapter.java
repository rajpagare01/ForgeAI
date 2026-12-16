package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.TaskComment;
import com.forgeai.project.domain.repository.TaskCommentRepository;
import com.forgeai.project.infrastructure.persistence.entity.TaskCommentJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataTaskCommentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TaskCommentRepositoryAdapter implements TaskCommentRepository {

    private final SpringDataTaskCommentRepository springDataRepository;

    @Override
    public TaskComment save(TaskComment comment) {
        if (comment.getId() != null) {
            Optional<TaskCommentJpaEntity> existingOpt = springDataRepository.findById(comment.getId());
            if (existingOpt.isPresent()) {
                TaskCommentJpaEntity existing = existingOpt.get();
                existing.setBody(comment.getBody());
                existing.setMentionsJson(comment.getMentionsJson());
                existing.setDeletedAt(comment.getDeletedAt());
                existing.setUpdatedAt(comment.getUpdatedAt() != null ? comment.getUpdatedAt() : Instant.now());
                return EntityDomainMapper.toDomain(springDataRepository.saveAndFlush(existing));
            }
        }
        return EntityDomainMapper.toDomain(springDataRepository.saveAndFlush(EntityDomainMapper.toEntity(comment)));
    }

    @Override
    public Optional<TaskComment> findById(UUID id) {
        return springDataRepository.findByIdAndDeletedAtIsNull(id).map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<TaskComment> findActiveByTaskId(UUID taskId) {
        return springDataRepository.findAllByTaskIdAndDeletedAtIsNullOrderByCreatedAtAsc(taskId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }
}
