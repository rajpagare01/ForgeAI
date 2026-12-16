package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.TaskWatcher;
import com.forgeai.project.domain.repository.TaskWatcherRepository;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataTaskWatcherRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class TaskWatcherRepositoryAdapter implements TaskWatcherRepository {

    private final SpringDataTaskWatcherRepository springDataRepository;

    @Override
    public TaskWatcher save(TaskWatcher watcher) {
        return EntityDomainMapper.toDomain(
                springDataRepository.saveAndFlush(EntityDomainMapper.toEntity(watcher)));
    }

    @Override
    public List<TaskWatcher> findAllByTaskId(UUID taskId) {
        return springDataRepository.findAllByTaskIdOrderByCreatedAtAsc(taskId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public boolean existsByTaskIdAndUserId(UUID taskId, UUID userId) {
        return springDataRepository.existsByTaskIdAndUserId(taskId, userId);
    }

    @Override
    public void deleteByTaskIdAndUserId(UUID taskId, UUID userId) {
        springDataRepository.deleteByTaskIdAndUserId(taskId, userId);
    }
}
