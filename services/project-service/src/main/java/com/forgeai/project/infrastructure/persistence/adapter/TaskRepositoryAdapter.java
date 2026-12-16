package com.forgeai.project.infrastructure.persistence.adapter;

import com.forgeai.project.domain.model.ProjectLabel;
import com.forgeai.project.domain.model.Task;
import com.forgeai.project.domain.model.TaskStatus;
import com.forgeai.project.domain.model.TaskType;
import com.forgeai.project.domain.repository.TaskPage;
import com.forgeai.project.domain.repository.TaskRepository;
import com.forgeai.project.domain.repository.TaskSearchCriteria;
import com.forgeai.project.infrastructure.persistence.entity.ProjectLabelJpaEntity;
import com.forgeai.project.infrastructure.persistence.entity.TaskJpaEntity;
import com.forgeai.project.infrastructure.persistence.mapper.EntityDomainMapper;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataProjectLabelRepository;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataTaskRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class TaskRepositoryAdapter implements TaskRepository {

    private final SpringDataTaskRepository springDataRepository;
    private final SpringDataProjectLabelRepository projectLabelRepository;

    @Override
    public Task save(Task task) {
        TaskJpaEntity saved = persistTaskEntity(task);
        return EntityDomainMapper.toDomain(saved);
    }

    @Override
    public List<Task> saveAll(Collection<Task> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return List.of();
        }
        List<Task> results = new ArrayList<>(tasks.size());
        for (Task t : tasks) {
            results.add(save(t));
        }
        return results;
    }

    private TaskJpaEntity persistTaskEntity(Task task) {
        if (task.getId() != null) {
            Optional<TaskJpaEntity> existingOpt = springDataRepository.findById(task.getId());
            if (existingOpt.isPresent()) {
                TaskJpaEntity existing = existingOpt.get();
                existing.setStatus(task.getStatus() != null ? task.getStatus() : TaskStatus.TODO);
                existing.setPriority(task.getPriority());
                existing.setTaskType(task.getTaskType() != null ? task.getTaskType() : TaskType.TASK);
                existing.setTitle(task.getTitle());
                existing.setDescription(task.getDescription());
                existing.setStartDate(task.getStartDate());
                existing.setDueDate(task.getDueDate());
                existing.setStoryPoints(task.getStoryPoints());
                existing.setEstimatedHours(task.getEstimatedHours());
                existing.setLoggedHours(task.getLoggedHours() != null ? task.getLoggedHours() : BigDecimal.ZERO);
                existing.setBoardRank(task.getBoardRank() != null && !task.getBoardRank().isBlank() ? task.getBoardRank() : "m");
                existing.setAssigneeId(task.getAssigneeId());
                existing.setRequirementId(task.getRequirementId());
                existing.setSprintId(task.getSprintId());
                existing.setMilestoneId(task.getMilestoneId());
                existing.setParentTaskId(task.getParentTaskId());
                existing.setDeletedAt(task.getDeletedAt());
                existing.setArchivedAt(task.getArchivedAt());
                existing.setUpdatedAt(task.getUpdatedAt() != null ? task.getUpdatedAt() : Instant.now());
                if (task.getLabels() != null) {
                    existing.setLabels(resolveLabelEntities(task.getProjectId(), task.getLabels()));
                }
                return springDataRepository.saveAndFlush(existing);
            }
        }
        TaskJpaEntity entity = EntityDomainMapper.toEntity(task);
        if (task.getLabels() != null) {
            entity.setLabels(resolveLabelEntities(task.getProjectId(), task.getLabels()));
        }
        return springDataRepository.saveAndFlush(entity);
    }

    private Set<ProjectLabelJpaEntity> resolveLabelEntities(UUID projectId, List<ProjectLabel> labels) {
        if (labels == null || labels.isEmpty()) {
            return new LinkedHashSet<>();
        }
        List<UUID> ids = labels.stream()
                .map(ProjectLabel::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return new LinkedHashSet<>();
        }
        return new LinkedHashSet<>(projectLabelRepository.findAllByProjectIdAndIdIn(projectId, ids));
    }

    @Override
    public Optional<Task> findById(UUID id) {
        return springDataRepository.findActiveByIdWithLabels(id)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Task> findByIdAndOrganizationId(UUID id, UUID organizationId) {
        return springDataRepository.findActiveByIdAndOrganizationIdWithLabels(id, organizationId)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Task> findByProjectIdAndTaskKey(UUID projectId, String taskKey) {
        return springDataRepository.findByProjectIdAndTaskKeyAndDeletedAtIsNull(projectId, taskKey)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Task> findByOrganizationIdAndTaskKey(UUID organizationId, String taskKey) {
        return springDataRepository.findByOrganizationIdAndTaskKeyAndDeletedAtIsNull(organizationId, taskKey)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Task> findByOrganizationIdAndTaskKeyIgnoreCase(UUID organizationId, String taskKey) {
        return springDataRepository.findByOrganizationIdAndTaskKeyIgnoreCaseAndDeletedAtIsNull(organizationId, taskKey)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public Optional<Task> findByWorkspaceIdAndTaskKeyIgnoreCase(UUID workspaceId, String taskKey) {
        return springDataRepository.findByWorkspaceIdAndTaskKeyIgnoreCaseAndDeletedAtIsNull(workspaceId, taskKey)
                .map(EntityDomainMapper::toDomain);
    }

    @Override
    public List<Task> findAllByIdInAndProjectId(Collection<UUID> ids, UUID projectId) {
        if (ids == null || ids.isEmpty()) return List.of();
        return springDataRepository.findAllByIdInAndProjectIdWithLabels(ids, projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findAllByTaskKeyIgnoreCase(String taskKey) {
        return springDataRepository.findAllByTaskKeyIgnoreCaseAndDeletedAtIsNull(taskKey).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findAllByOrganizationIdAndProjectId(UUID organizationId, UUID projectId) {
        return springDataRepository.findActiveByOrganizationIdAndProjectIdWithLabels(organizationId, projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findAllByOrganizationIdAndProjectIdIn(UUID organizationId, Collection<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) return List.of();
        return springDataRepository.findAllByOrganizationIdAndProjectIdInAndDeletedAtIsNull(organizationId, projectIds).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findAllByOrganizationIdAndProjectIdAndStatus(UUID organizationId, UUID projectId, TaskStatus status) {
        return springDataRepository.findActiveByOrganizationIdAndProjectIdAndStatusWithLabels(organizationId, projectId, status).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findAllByProjectId(UUID projectId) {
        return springDataRepository.findActiveByProjectIdWithLabels(projectId).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findAllByProjectIdIn(Collection<UUID> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) return List.of();
        return springDataRepository.findAllByProjectIdInAndDeletedAtIsNull(projectIds).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findAllByProjectIdAndStatus(UUID projectId, TaskStatus status) {
        return springDataRepository.findActiveByProjectIdAndStatusWithLabels(projectId, status).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public List<Task> findAllByOrganizationIdAndAssigneeId(UUID organizationId, UUID assigneeId) {
        return springDataRepository.findAllByOrganizationIdAndAssigneeIdAndDeletedAtIsNull(organizationId, assigneeId).stream()
                .map(EntityDomainMapper::toDomain)
                .collect(Collectors.toList());
    }

    @Override
    public TaskPage searchTasks(TaskSearchCriteria criteria) {
        Specification<TaskJpaEntity> spec = buildSpecification(criteria);
        Sort sort = buildSort(criteria.sortBy(), criteria.sortDir());

        boolean hasPagination = criteria.page() != null || criteria.size() != null;
        if (hasPagination) {
            int page = criteria.page() != null && criteria.page() >= 0 ? criteria.page() : 0;
            int size = criteria.size() != null && criteria.size() > 0 ? Math.min(criteria.size(), 200) : 50;
            Pageable pageable = PageRequest.of(page, size, sort);
            Page<TaskJpaEntity> pageRes = springDataRepository.findAll(spec, pageable);
            List<Task> items = hydrateLabelsPreservingOrder(pageRes.getContent());
            return new TaskPage(items, pageRes.getTotalElements(), page, size, pageRes.getTotalPages());
        } else {
            List<TaskJpaEntity> rows = springDataRepository.findAll(spec, sort);
            List<Task> items = hydrateLabelsPreservingOrder(rows);
            return new TaskPage(items, items.size(), 0, items.isEmpty() ? 0 : items.size(), items.isEmpty() ? 0 : 1);
        }
    }

    private List<Task> hydrateLabelsPreservingOrder(List<TaskJpaEntity> rows) {
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = rows.stream().map(TaskJpaEntity::getId).toList();
        Map<UUID, TaskJpaEntity> withLabels = springDataRepository.findAllByIdInWithLabels(ids).stream()
                .collect(Collectors.toMap(TaskJpaEntity::getId, Function.identity(), (a, b) -> a));
        List<Task> result = new ArrayList<>(rows.size());
        for (TaskJpaEntity row : rows) {
            TaskJpaEntity hydrated = withLabels.getOrDefault(row.getId(), row);
            result.add(EntityDomainMapper.toDomain(hydrated));
        }
        return result;
    }

    private Specification<TaskJpaEntity> buildSpecification(TaskSearchCriteria c) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.equal(root.get("projectId"), c.projectId()));
            if (c.organizationId() != null) {
                predicates.add(cb.equal(root.get("organizationId"), c.organizationId()));
            }
            if (c.workspaceId() != null) {
                predicates.add(cb.equal(root.get("workspaceId"), c.workspaceId()));
            }
            if (c.query() != null && !c.query().isBlank()) {
                String pattern = "%" + c.query().trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("taskKey")), pattern),
                        cb.like(cb.lower(root.get("title")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern)
                ));
            }
            if (c.status() != null) {
                predicates.add(cb.equal(root.get("status"), c.status()));
            }
            if (c.priority() != null) {
                predicates.add(cb.equal(root.get("priority"), c.priority()));
            }
            if (c.taskType() != null) {
                predicates.add(cb.equal(root.get("taskType"), c.taskType()));
            }
            if (c.assigneeId() != null) {
                predicates.add(cb.equal(root.get("assigneeId"), c.assigneeId()));
            }
            if (c.labelId() != null) {
                Join<TaskJpaEntity, ProjectLabelJpaEntity> labelJoin = root.join("labels");
                predicates.add(cb.equal(labelJoin.get("id"), c.labelId()));
                if (query != null) {
                    query.distinct(true);
                }
            }
            if (Boolean.TRUE.equals(c.backlogOnly())) {
                predicates.add(cb.isNull(root.get("sprintId")));
            } else if (c.sprintId() != null) {
                predicates.add(cb.equal(root.get("sprintId"), c.sprintId()));
            }
            if (c.milestoneId() != null) {
                predicates.add(cb.equal(root.get("milestoneId"), c.milestoneId()));
            }
            if (c.parentTaskId() != null) {
                predicates.add(cb.equal(root.get("parentTaskId"), c.parentTaskId()));
            }
            if (Boolean.TRUE.equals(c.overdue())) {
                predicates.add(cb.isNotNull(root.get("dueDate")));
                predicates.add(cb.lessThan(root.get("dueDate"), Instant.now()));
                predicates.add(cb.notEqual(root.get("status"), TaskStatus.DONE));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private Sort buildSort(String sortBy, String sortDir) {
        Sort.Direction direction = "desc".equalsIgnoreCase(sortDir) ? Sort.Direction.DESC : Sort.Direction.ASC;
        if (sortBy == null || sortBy.isBlank()) {
            return Sort.by(Sort.Order.asc("boardRank"), Sort.Order.asc("createdAt"));
        }
        String field = switch (sortBy.trim()) {
            case "createdAt" -> "createdAt";
            case "updatedAt" -> "updatedAt";
            case "dueDate" -> "dueDate";
            case "startDate" -> "startDate";
            case "priority" -> "priority";
            case "taskKey" -> "taskKey";
            case "title" -> "title";
            case "storyPoints" -> "storyPoints";
            case "status" -> "status";
            default -> "boardRank";
        };
        return Sort.by(new Sort.Order(direction, field), Sort.Order.asc("createdAt"));
    }

    @Override
    public List<Task> findAllByProjectIdAndSprintId(UUID projectId, UUID sprintId) {
        return springDataRepository.findActiveByProjectIdAndSprintIdWithLabels(projectId, sprintId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public List<Task> findAllByProjectIdAndSprintIdIn(UUID projectId, Collection<UUID> sprintIds) {
        if (sprintIds == null || sprintIds.isEmpty()) {
            return List.of();
        }
        return springDataRepository.findAllByProjectIdAndSprintIdInAndDeletedAtIsNull(projectId, sprintIds).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public List<Task> findAllByProjectIdAndParentTaskId(UUID projectId, UUID parentTaskId) {
        return springDataRepository.findActiveByProjectIdAndParentTaskIdWithLabels(projectId, parentTaskId).stream()
                .map(EntityDomainMapper::toDomain)
                .toList();
    }

    @Override
    public Map<UUID, SubtaskCount> findSubtaskCountsByParentIds(UUID projectId, Collection<UUID> parentIds) {
        if (parentIds == null || parentIds.isEmpty()) {
            return Map.of();
        }
        List<Object[]> rows = springDataRepository.countSubtasksByParentIds(projectId, parentIds);
        Map<UUID, SubtaskCount> counts = new HashMap<>();
        for (Object[] row : rows) {
            if (row != null && row.length >= 3 && row[0] instanceof UUID parentId) {
                int total = row[1] instanceof Number n ? n.intValue() : 0;
                int done = row[2] instanceof Number n ? n.intValue() : 0;
                counts.put(parentId, new SubtaskCount(total, done));
            }
        }
        return counts;
    }

    @Override
    public long countActiveByProjectIdAndStatus(UUID projectId, TaskStatus status) {
        return springDataRepository.countByProjectIdAndStatusAndDeletedAtIsNull(projectId, status);
    }

    @Override
    public boolean existsByProjectIdAndTaskKey(UUID projectId, String taskKey) {
        return springDataRepository.existsByProjectIdAndTaskKey(projectId, taskKey);
    }
}
