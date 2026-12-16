package com.forgeai.project.application.service;

import com.forgeai.project.application.command.CreateMilestoneCommand;
import com.forgeai.project.application.command.UpdateMilestoneCommand;
import com.forgeai.project.domain.event.MilestoneLifecycleEvent;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.ResourceNotFoundException;
import com.forgeai.project.domain.model.Milestone;
import com.forgeai.project.domain.model.MilestoneStatus;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.repository.MilestoneRepository;
import com.forgeai.project.infrastructure.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class MilestoneApplicationService {

    private final MilestoneRepository milestoneRepository;
    private final TaskApplicationService taskApplicationService;
    private final OutboxService outboxService;

    @Autowired(required = false)
    private AuditService auditService;

    @Transactional
    public Milestone createMilestone(UUID organizationId, UUID projectId, UUID userId, CreateMilestoneCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create milestones");
        }
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        Instant now = Instant.now();
        Milestone milestone = Milestone.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(project.getOrganizationId())
                .title(command.title().trim())
                .description(command.description())
                .targetDate(command.targetDate())
                .status(MilestoneStatus.OPEN)
                .createdAt(now)
                .updatedAt(now)
                .build();

        Milestone saved = milestoneRepository.save(milestone);
        publishEvent("MILESTONE_CREATED", saved, userId, now);
        recordAudit(saved, userId, "MILESTONE_CREATED", "CREATE", Map.of("title", saved.getTitle()));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<Milestone> listMilestones(UUID organizationId, UUID projectId, UUID userId) {
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        return milestoneRepository.findAllByProjectId(project.getId());
    }

    @Transactional
    public Milestone updateMilestone(UUID organizationId, UUID milestoneId, UUID userId, UpdateMilestoneCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update milestones");
        }
        Milestone existing = milestoneRepository.findById(milestoneId)
                .orElseThrow(() -> new ResourceNotFoundException("Milestone not found: id=" + milestoneId));
        Project project = taskApplicationService.resolveProject(organizationId, existing.getProjectId(), userId);
        taskApplicationService.verifyProjectWriteAccess(project, userId);

        if (command.title() != null) {
            if (command.title().isBlank()) {
                throw new IllegalArgumentException("Milestone title cannot be blank");
            }
            existing.setTitle(command.title().trim());
        }
        if (command.description() != null) {
            existing.setDescription(command.description());
        }
        if (Boolean.TRUE.equals(command.clearTargetDate())) {
            existing.setTargetDate(null);
        } else if (command.targetDate() != null) {
            existing.setTargetDate(command.targetDate());
        }
        if (command.status() != null) {
            existing.setStatus(command.status());
        }
        Instant now = Instant.now();
        existing.setUpdatedAt(now);

        Milestone updated = milestoneRepository.save(existing);
        publishEvent("MILESTONE_UPDATED", updated, userId, now);
        recordAudit(updated, userId, "MILESTONE_UPDATED", "UPDATE", Map.of("status", updated.getStatus().name()));
        return updated;
    }

    private void publishEvent(String eventType, Milestone milestone, UUID actorId, Instant now) {
        UUID effectiveOrgId = milestone.getOrganizationId() != null
                ? milestone.getOrganizationId()
                : UUID.fromString("00000000-0000-0000-0000-000000000000");
        outboxService.publish(MilestoneLifecycleEvent.builder()
                .eventType(eventType)
                .milestoneId(milestone.getId())
                .projectId(milestone.getProjectId())
                .workspaceId(milestone.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .title(milestone.getTitle())
                .status(milestone.getStatus())
                .actorId(actorId)
                .timestamp(now)
                .build(), "trace-milestone-" + milestone.getId());
    }

    private void recordAudit(Milestone m, UUID actorId, String eventType, String action, Map<String, Object> metadata) {
        if (auditService != null) {
            auditService.recordEvent(
                    m.getOrganizationId(),
                    m.getWorkspaceId(),
                    actorId != null ? actorId.toString() : null,
                    eventType,
                    "MILESTONE",
                    m.getId().toString(),
                    action,
                    "SUCCESS",
                    metadata
            );
        }
    }
}
