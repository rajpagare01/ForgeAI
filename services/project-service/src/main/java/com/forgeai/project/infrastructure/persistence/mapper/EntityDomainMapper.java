package com.forgeai.project.infrastructure.persistence.mapper;

import com.forgeai.project.domain.model.*;
import com.forgeai.project.infrastructure.persistence.entity.*;
import jakarta.persistence.Persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class EntityDomainMapper {

    private EntityDomainMapper() {}

    public static UserDirectory toDomain(UserDirectoryJpaEntity entity) {
        if (entity == null) return null;
        return UserDirectory.builder()
                .id(entity.getId())
                .email(entity.getEmail())
                .firstName(entity.getFirstName())
                .lastName(entity.getLastName())
                .status(entity.getStatus())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static UserDirectoryJpaEntity toEntity(UserDirectory domain) {
        if (domain == null) return null;
        return UserDirectoryJpaEntity.builder()
                .id(domain.getId())
                .email(domain.getEmail())
                .firstName(domain.getFirstName())
                .lastName(domain.getLastName())
                .status(domain.getStatus() != null ? domain.getStatus() : "ACTIVE")
                .updatedAt(domain.getUpdatedAt())
                .build();
    }

    public static Workspace toDomain(WorkspaceJpaEntity entity) {
        if (entity == null) return null;
        return Workspace.builder()
                .id(entity.getId())
                .type(entity.getType())
                .ownerUserId(entity.getOwnerUserId())
                .organizationId(entity.getOrganizationId())
                .name(entity.getName())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static WorkspaceJpaEntity toEntity(Workspace domain) {
        if (domain == null) return null;
        return WorkspaceJpaEntity.builder()
                .id(domain.getId())
                .type(domain.getType())
                .ownerUserId(domain.getOwnerUserId())
                .organizationId(domain.getOrganizationId())
                .name(domain.getName())
                .createdAt(domain.getCreatedAt())
                .updatedAt(domain.getUpdatedAt())
                .build();
    }

    public static Project toDomain(ProjectJpaEntity entity) {
        if (entity == null) return null;
        return Project.builder()
                .id(entity.getId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .teamId(entity.getTeamId())
                .name(entity.getName())
                .key(entity.getKey())
                .description(entity.getDescription())
                .status(entity.getStatus())
                .deletedAt(entity.getDeletedAt())
                .archivedAt(entity.getArchivedAt())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static ProjectJpaEntity toEntity(Project domain) {
        if (domain == null) return null;
        return ProjectJpaEntity.builder()
                .id(domain.getId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .teamId(domain.getTeamId())
                .name(domain.getName())
                .key(domain.getKey())
                .description(domain.getDescription())
                .status(domain.getStatus() != null ? domain.getStatus() : ProjectStatus.ACTIVE)
                .deletedAt(domain.getDeletedAt())
                .archivedAt(domain.getArchivedAt())
                .createdAt(domain.getCreatedAt())
                .updatedAt(domain.getUpdatedAt())
                .build();
    }

    public static Requirement toDomain(RequirementJpaEntity entity) {
        if (entity == null) return null;
        return Requirement.builder()
                .id(entity.getId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .identifier(entity.getIdentifier())
                .title(entity.getTitle())
                .description(entity.getDescription())
                .status(entity.getStatus())
                .version(entity.getVersion())
                .deletedAt(entity.getDeletedAt())
                .archivedAt(entity.getArchivedAt())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static RequirementJpaEntity toEntity(Requirement domain) {
        if (domain == null) return null;
        return RequirementJpaEntity.builder()
                .id(domain.getId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .identifier(domain.getIdentifier())
                .title(domain.getTitle())
                .description(domain.getDescription())
                .status(domain.getStatus() != null ? domain.getStatus() : RequirementStatus.DRAFT)
                .version(domain.getVersion())
                .deletedAt(domain.getDeletedAt())
                .archivedAt(domain.getArchivedAt())
                .createdAt(domain.getCreatedAt())
                .updatedAt(domain.getUpdatedAt())
                .build();
    }

    public static ProjectLabel toDomain(ProjectLabelJpaEntity entity) {
        if (entity == null) return null;
        return ProjectLabel.builder()
                .id(entity.getId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .name(entity.getName())
                .color(entity.getColor())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public static ProjectLabelJpaEntity toEntity(ProjectLabel domain) {
        if (domain == null) return null;
        return ProjectLabelJpaEntity.builder()
                .id(domain.getId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .name(domain.getName())
                .color(domain.getColor() != null && !domain.getColor().isBlank() ? domain.getColor() : "#64748b")
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .build();
    }

    public static Task toDomain(TaskJpaEntity entity) {
        if (entity == null) return null;
        List<ProjectLabel> mappedLabels = new ArrayList<>();
        if (entity.getLabels() != null && Persistence.getPersistenceUtil().isLoaded(entity, "labels")) {
            mappedLabels = entity.getLabels().stream()
                    .map(EntityDomainMapper::toDomain)
                    .sorted(Comparator.comparing(ProjectLabel::getName, String.CASE_INSENSITIVE_ORDER))
                    .toList();
        }
        return Task.builder()
                .id(entity.getId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .requirementId(entity.getRequirementId())
                .sprintId(entity.getSprintId())
                .milestoneId(entity.getMilestoneId())
                .parentTaskId(entity.getParentTaskId())
                .taskKey(entity.getTaskKey())
                .title(entity.getTitle())
                .description(entity.getDescription())
                .status(entity.getStatus())
                .priority(entity.getPriority())
                .taskType(entity.getTaskType() != null ? entity.getTaskType() : TaskType.TASK)
                .startDate(entity.getStartDate())
                .dueDate(entity.getDueDate())
                .storyPoints(entity.getStoryPoints())
                .estimatedHours(entity.getEstimatedHours())
                .loggedHours(entity.getLoggedHours() != null ? entity.getLoggedHours() : BigDecimal.ZERO)
                .boardRank(entity.getBoardRank() != null ? entity.getBoardRank() : "m")
                .assigneeId(entity.getAssigneeId())
                .reporterId(entity.getReporterId())
                .version(entity.getVersion())
                .deletedAt(entity.getDeletedAt())
                .archivedAt(entity.getArchivedAt())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .labels(mappedLabels)
                .build();
    }

    public static TaskJpaEntity toEntity(Task domain) {
        if (domain == null) return null;
        return TaskJpaEntity.builder()
                .id(domain.getId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .requirementId(domain.getRequirementId())
                .sprintId(domain.getSprintId())
                .milestoneId(domain.getMilestoneId())
                .parentTaskId(domain.getParentTaskId())
                .taskKey(domain.getTaskKey())
                .title(domain.getTitle())
                .description(domain.getDescription())
                .status(domain.getStatus() != null ? domain.getStatus() : TaskStatus.TODO)
                .priority(domain.getPriority() != null ? domain.getPriority() : TaskPriority.MEDIUM)
                .taskType(domain.getTaskType() != null ? domain.getTaskType() : TaskType.TASK)
                .startDate(domain.getStartDate())
                .dueDate(domain.getDueDate())
                .storyPoints(domain.getStoryPoints())
                .estimatedHours(domain.getEstimatedHours())
                .loggedHours(domain.getLoggedHours() != null ? domain.getLoggedHours() : BigDecimal.ZERO)
                .boardRank(domain.getBoardRank() != null && !domain.getBoardRank().isBlank() ? domain.getBoardRank() : "m")
                .assigneeId(domain.getAssigneeId())
                .reporterId(domain.getReporterId())
                .version(domain.getVersion())
                .deletedAt(domain.getDeletedAt())
                .archivedAt(domain.getArchivedAt())
                .createdAt(domain.getCreatedAt())
                .updatedAt(domain.getUpdatedAt())
                .build();
    }

    public static Sprint toDomain(SprintJpaEntity entity) {
        if (entity == null) return null;
        return Sprint.builder()
                .id(entity.getId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .name(entity.getName())
                .goal(entity.getGoal())
                .status(entity.getStatus())
                .startDate(entity.getStartDate())
                .endDate(entity.getEndDate())
                .completedAt(entity.getCompletedAt())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static SprintJpaEntity toEntity(Sprint domain) {
        if (domain == null) return null;
        return SprintJpaEntity.builder()
                .id(domain.getId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .name(domain.getName())
                .goal(domain.getGoal())
                .status(domain.getStatus() != null ? domain.getStatus() : SprintStatus.PLANNED)
                .startDate(domain.getStartDate())
                .endDate(domain.getEndDate())
                .completedAt(domain.getCompletedAt())
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .updatedAt(domain.getUpdatedAt() != null ? domain.getUpdatedAt() : Instant.now())
                .build();
    }

    public static Milestone toDomain(MilestoneJpaEntity entity) {
        if (entity == null) return null;
        return Milestone.builder()
                .id(entity.getId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .title(entity.getTitle())
                .description(entity.getDescription())
                .targetDate(entity.getTargetDate())
                .status(entity.getStatus())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static MilestoneJpaEntity toEntity(Milestone domain) {
        if (domain == null) return null;
        return MilestoneJpaEntity.builder()
                .id(domain.getId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .title(domain.getTitle())
                .description(domain.getDescription())
                .targetDate(domain.getTargetDate())
                .status(domain.getStatus() != null ? domain.getStatus() : MilestoneStatus.OPEN)
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .updatedAt(domain.getUpdatedAt() != null ? domain.getUpdatedAt() : Instant.now())
                .build();
    }

    public static TaskDependency toDomain(TaskDependencyJpaEntity entity) {
        if (entity == null) return null;
        return TaskDependency.builder()
                .id(entity.getId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .sourceTaskId(entity.getSourceTaskId())
                .targetTaskId(entity.getTargetTaskId())
                .dependencyType(entity.getDependencyType())
                .createdBy(entity.getCreatedBy())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public static TaskDependencyJpaEntity toEntity(TaskDependency domain) {
        if (domain == null) return null;
        return TaskDependencyJpaEntity.builder()
                .id(domain.getId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .sourceTaskId(domain.getSourceTaskId())
                .targetTaskId(domain.getTargetTaskId())
                .dependencyType(domain.getDependencyType())
                .createdBy(domain.getCreatedBy())
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .build();
    }

    public static CodeLink toDomain(CodeLinkJpaEntity entity) {
        if (entity == null) return null;
        return CodeLink.builder()
                .id(entity.getId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .taskId(entity.getTaskId())
                .linkType(entity.getLinkType())
                .externalRef(entity.getExternalRef())
                .repositoryId(entity.getRepositoryId())
                .createdBy(entity.getCreatedBy())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public static CodeLinkJpaEntity toEntity(CodeLink domain) {
        if (domain == null) return null;
        return CodeLinkJpaEntity.builder()
                .id(domain.getId())
                .workspaceId(domain.getWorkspaceId() != null ? domain.getWorkspaceId() : domain.getOrganizationId())
                .organizationId(domain.getOrganizationId())
                .taskId(domain.getTaskId())
                .linkType(domain.getLinkType())
                .externalRef(domain.getExternalRef())
                .repositoryId(domain.getRepositoryId())
                .createdBy(domain.getCreatedBy() != null ? domain.getCreatedBy() : "USER")
                .createdAt(domain.getCreatedAt())
                .build();
    }

    public static TraceabilityLink toDomain(TraceabilityLinkJpaEntity entity) {
        if (entity == null) return null;
        return TraceabilityLink.builder()
                .id(entity.getId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .projectId(entity.getProjectId())
                .sourceType(TraceabilityType.valueOf(entity.getSourceType()))
                .sourceId(entity.getSourceId())
                .targetType(TraceabilityType.valueOf(entity.getTargetType()))
                .targetId(entity.getTargetId())
                .repositoryId(entity.getRepositoryId())
                .externalReference(entity.getExternalReference())
                .linkOrigin(LinkOrigin.valueOf(entity.getLinkOrigin()))
                .confidence(ConfidenceLevel.valueOf(entity.getConfidence()))
                .evidence(entity.getEvidence())
                .active(entity.isActive())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static TraceabilityLinkJpaEntity toEntity(TraceabilityLink domain) {
        if (domain == null) return null;
        Instant now = Instant.now();
        return TraceabilityLinkJpaEntity.builder()
                .id(domain.getId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .projectId(domain.getProjectId())
                .sourceType(domain.getSourceType() != null ? domain.getSourceType().name() : TraceabilityType.REQUIREMENT.name())
                .sourceId(domain.getSourceId())
                .targetType(domain.getTargetType() != null ? domain.getTargetType().name() : TraceabilityType.TASK.name())
                .targetId(domain.getTargetId())
                .repositoryId(domain.getRepositoryId())
                .externalReference(domain.getExternalReference())
                .linkOrigin(domain.getLinkOrigin() != null ? domain.getLinkOrigin().name() : LinkOrigin.DERIVED.name())
                .confidence(domain.getConfidence() != null ? domain.getConfidence().name() : ConfidenceLevel.HIGH.name())
                .evidence(domain.getEvidence())
                .active(domain.isActive())
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : now)
                .updatedAt(domain.getUpdatedAt() != null ? domain.getUpdatedAt() : now)
                .build();
    }

    public static ProjectRepositoryLink toDomain(ProjectRepositoryLinkJpaEntity entity) {
        if (entity == null) return null;
        return ProjectRepositoryLink.builder()
                .id(entity.getId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .projectId(entity.getProjectId())
                .repositoryId(entity.getRepositoryId())
                .repositoryName(entity.getRepositoryName())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public static ProjectRepositoryLinkJpaEntity toEntity(ProjectRepositoryLink domain) {
        if (domain == null) return null;
        return ProjectRepositoryLinkJpaEntity.builder()
                .id(domain.getId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .projectId(domain.getProjectId())
                .repositoryId(domain.getRepositoryId())
                .repositoryName(domain.getRepositoryName())
                .createdAt(domain.getCreatedAt())
                .build();
    }

    public static TraceabilitySnapshot toDomain(TraceabilitySnapshotJpaEntity entity) {
        if (entity == null) return null;
        return TraceabilitySnapshot.builder()
                .id(entity.getId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .projectId(entity.getProjectId())
                .snapshotName(entity.getSnapshotName())
                .prNumber(entity.getPrNumber())
                .commitSha(entity.getCommitSha())
                .repositoryId(entity.getRepositoryId())
                .createdBy(entity.getCreatedBy())
                .schemaVersion(entity.getSchemaVersion())
                .snapshotData(entity.getSnapshotData())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public static TraceabilitySnapshotJpaEntity toEntity(TraceabilitySnapshot domain) {
        if (domain == null) return null;
        return TraceabilitySnapshotJpaEntity.builder()
                .id(domain.getId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .projectId(domain.getProjectId())
                .snapshotName(domain.getSnapshotName())
                .prNumber(domain.getPrNumber())
                .commitSha(domain.getCommitSha())
                .repositoryId(domain.getRepositoryId())
                .createdBy(domain.getCreatedBy())
                .schemaVersion(domain.getSchemaVersion() != null ? domain.getSchemaVersion() : "1.0")
                .snapshotData(domain.getSnapshotData())
                .createdAt(domain.getCreatedAt())
                .build();
    }

    public static TaskComment toDomain(TaskCommentJpaEntity entity) {
        if (entity == null) return null;
        return TaskComment.builder()
                .id(entity.getId())
                .taskId(entity.getTaskId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .authorId(entity.getAuthorId())
                .body(entity.getBody())
                .mentionsJson(entity.getMentionsJson())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .deletedAt(entity.getDeletedAt())
                .build();
    }

    public static TaskCommentJpaEntity toEntity(TaskComment domain) {
        if (domain == null) return null;
        return TaskCommentJpaEntity.builder()
                .id(domain.getId())
                .taskId(domain.getTaskId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .authorId(domain.getAuthorId())
                .body(domain.getBody())
                .mentionsJson(domain.getMentionsJson())
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .updatedAt(domain.getUpdatedAt() != null ? domain.getUpdatedAt() : Instant.now())
                .deletedAt(domain.getDeletedAt())
                .build();
    }

    public static TaskWatcher toDomain(TaskWatcherJpaEntity entity) {
        if (entity == null) return null;
        return TaskWatcher.builder()
                .taskId(entity.getTaskId())
                .userId(entity.getUserId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public static TaskWatcherJpaEntity toEntity(TaskWatcher domain) {
        if (domain == null) return null;
        return TaskWatcherJpaEntity.builder()
                .taskId(domain.getTaskId())
                .userId(domain.getUserId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .build();
    }

    public static TaskActivityLog toDomain(TaskActivityLogJpaEntity entity) {
        if (entity == null) return null;
        return TaskActivityLog.builder()
                .id(entity.getId())
                .taskId(entity.getTaskId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .actorId(entity.getActorId())
                .action(entity.getAction())
                .fieldName(entity.getFieldName())
                .oldValue(entity.getOldValue())
                .newValue(entity.getNewValue())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public static TaskActivityLogJpaEntity toEntity(TaskActivityLog domain) {
        if (domain == null) return null;
        return TaskActivityLogJpaEntity.builder()
                .id(domain.getId())
                .taskId(domain.getTaskId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .actorId(domain.getActorId())
                .action(domain.getAction())
                .fieldName(domain.getFieldName())
                .oldValue(domain.getOldValue())
                .newValue(domain.getNewValue())
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .build();
    }

    public static TaskAttachment toDomain(TaskAttachmentJpaEntity entity) {
        if (entity == null) return null;
        return TaskAttachment.builder()
                .id(entity.getId())
                .taskId(entity.getTaskId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .uploadedBy(entity.getUploadedBy())
                .fileName(entity.getFileName())
                .contentType(entity.getContentType())
                .sizeBytes(entity.getSizeBytes())
                .storageKey(entity.getStorageKey())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    public static TaskAttachmentJpaEntity toEntity(TaskAttachment domain) {
        if (domain == null) return null;
        return TaskAttachmentJpaEntity.builder()
                .id(domain.getId())
                .taskId(domain.getTaskId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .uploadedBy(domain.getUploadedBy())
                .fileName(domain.getFileName())
                .contentType(domain.getContentType())
                .sizeBytes(domain.getSizeBytes())
                .storageKey(domain.getStorageKey())
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .build();
    }

    public static ProjectWorkflowColumn toDomain(ProjectWorkflowColumnJpaEntity entity) {
        if (entity == null) return null;
        return ProjectWorkflowColumn.builder()
                .id(entity.getId())
                .projectId(entity.getProjectId())
                .workspaceId(entity.getWorkspaceId())
                .organizationId(entity.getOrganizationId())
                .statusKey(entity.getStatusKey())
                .displayName(entity.getDisplayName())
                .position(entity.getPosition())
                .wipLimit(entity.getWipLimit())
                .terminal(entity.isTerminal())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static ProjectWorkflowColumnJpaEntity toEntity(ProjectWorkflowColumn domain) {
        if (domain == null) return null;
        return ProjectWorkflowColumnJpaEntity.builder()
                .id(domain.getId())
                .projectId(domain.getProjectId())
                .workspaceId(domain.getWorkspaceId())
                .organizationId(domain.getOrganizationId())
                .statusKey(domain.getStatusKey())
                .displayName(domain.getDisplayName())
                .position(domain.getPosition())
                .wipLimit(domain.getWipLimit())
                .terminal(domain.isTerminal())
                .createdAt(domain.getCreatedAt() != null ? domain.getCreatedAt() : Instant.now())
                .updatedAt(domain.getUpdatedAt() != null ? domain.getUpdatedAt() : Instant.now())
                .build();
    }
}
