package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.TaskAttachment;
import com.forgeai.project.domain.repository.TaskAttachmentRepository;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataTaskAttachmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TaskAttachmentRepositoryAdapter implements TaskAttachmentRepository {

    private final SpringDataTaskAttachmentRepository springDataRepository;

    @Override
    public TaskAttachment save(TaskAttachment attachment) {
        return EntityDomainMapper.toDomain(
                springDataRepository.saveAndFlush(EntityDomainMapper.toEntity(attachment)));
    }

    @Override
    public Optional<TaskAttachment> findById(UUID id) {
        return springDataRepository.findById(id).map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<TaskAttachment> findAllByTaskId(UUID taskId) {
        return springDataRepository.findAllByTaskIdOrderByCreatedAtDesc(taskId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public void deleteById(UUID id) {
        springDataRepository.deleteById(id);
    }
}
