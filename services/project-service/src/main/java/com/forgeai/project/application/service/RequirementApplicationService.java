package com.forgeai.project.application.service;

import com.forgeai.project.application.command.CreateRequirementCommand;
import com.forgeai.project.application.command.UpdateRequirementCommand;
import com.forgeai.project.domain.event.ProjectLifecycleEvent;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.DuplicateResourceException;
import com.forgeai.project.domain.exception.ResourceNotFoundException;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.Requirement;
import com.forgeai.project.domain.model.RequirementStatus;
import com.forgeai.project.domain.repository.ProjectRepository;
import com.forgeai.project.domain.repository.RequirementRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.outbox.OutboxService;
import com.forgeai.project.infrastructure.persistence.entity.WorkspaceJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import jakarta.persistence.OptimisticLockException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RequirementApplicationService {

    private final ProjectRepository projectRepository;
    private final RequirementRepository requirementRepository;
    private final SpringDataWorkspaceRepository workspaceRepository;

    @Autowired(required = false)
    private IdentityServiceClient identityServiceClient;

    @Autowired(required = false)
    private OutboxService outboxService;

    @Autowired(required = false)
    private AuditService auditService;

    public void setIdentityServiceClient(IdentityServiceClient identityServiceClient) {
        this.identityServiceClient = identityServiceClient;
    }

    @Transactional(readOnly = true)
    public void authorizeRequirementCreation(UUID organizationId, UUID projectId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create requirements");
        }
        Project project = resolveProject(organizationId, projectId, userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);
    }

    @Transactional
    public Requirement createRequirement(UUID organizationId, UUID projectId, CreateRequirementCommand command) {
        return createRequirement(organizationId, projectId, null, command);
    }

    @Transactional
    public Requirement createRequirement(UUID organizationId, UUID projectId, UUID userId, CreateRequirementCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create requirements");
        }
        Project project = resolveProject(organizationId, projectId, userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);
        UUID effectiveOrgId = project.getOrganizationId();

        String effectiveIdentifier = command.identifier().trim().toUpperCase();
        if (requirementRepository.existsByProjectIdAndIdentifier(projectId, effectiveIdentifier)) {
            var existingList = effectiveOrgId != null
                    ? requirementRepository.findAllByOrganizationIdAndProjectId(effectiveOrgId, projectId)
                    : requirementRepository.findAllByProjectId(projectId);
            for (Requirement r : existingList) {
                if (effectiveIdentifier.equalsIgnoreCase(r.getIdentifier())) {
                    if (r.getTitle() != null && r.getTitle().equalsIgnoreCase(command.title())) {
                        log.info("Requirement {} already exists with matching title; returning existing requirement idempotently", effectiveIdentifier);
                        return r;
                    }
                }
            }
            int suffix = 1;
            while (requirementRepository.existsByProjectIdAndIdentifier(projectId, effectiveIdentifier + "-" + suffix)) {
                suffix++;
            }
            effectiveIdentifier = effectiveIdentifier + "-" + suffix;
        }

        Instant now = Instant.now();
        Requirement requirement = Requirement.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(effectiveOrgId)
                .identifier(effectiveIdentifier)
                .title(command.title())
                .description(command.description())
                .status(RequirementStatus.DRAFT)
                .version(1)
                .createdAt(now)
                .updatedAt(now)
                .build();

        Requirement saved = requirementRepository.save(requirement);
        if (auditService != null) {
            auditService.recordEvent(
                    effectiveOrgId,
                    project.getWorkspaceId(),
                    userId.toString(),
                    "REQUIREMENT_CREATED",
                    "REQUIREMENT",
                    saved.getId().toString(),
                    "CREATE",
                    "SUCCESS",
                    java.util.Map.of("identifier", saved.getIdentifier(), "projectId", projectId.toString())
            );
        }
        log.info("Created requirement: id={}, identifier={}, projectId={}", saved.getId(), saved.getIdentifier(), projectId);
        return saved;
    }

    @Transactional
    public Requirement updateRequirement(UUID organizationId, UUID requirementId, UUID userId, UpdateRequirementCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to update requirements");
        }
        if (command == null) {
            throw new IllegalArgumentException("UpdateRequirementCommand cannot be null");
        }
        Requirement req = requirementRepository.findById(requirementId)
                .orElseThrow(() -> new ResourceNotFoundException("Requirement not found: id=" + requirementId));
        Project project = resolveProject(organizationId, req.getProjectId(), userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);

        if (command.version() != null && req.getVersion() != null && !command.version().equals(req.getVersion())) {
            throw new OptimisticLockException("Requirement " + requirementId + " has version " + req.getVersion());
        }
        if (command.title() != null) {
            if (command.title().isBlank()) {
                throw new IllegalArgumentException("Requirement title cannot be blank");
            }
            req.setTitle(command.title().trim());
        }
        if (command.description() != null) {
            req.setDescription(command.description());
        }
        if (command.status() != null) {
            req.setStatus(command.status());
        }
        Instant now = Instant.now();
        req.setUpdatedAt(now);
        Requirement saved = requirementRepository.save(req);

        UUID effectiveOrgId = project.getOrganizationId();
        if (outboxService != null) {
            outboxService.publish(ProjectLifecycleEvent.builder()
                    .eventType("REQUIREMENT_UPDATED")
                    .aggregateType("REQUIREMENT")
                    .aggregateUuid(saved.getId())
                    .projectId(saved.getProjectId())
                    .workspaceId(saved.getWorkspaceId())
                    .organizationId(effectiveOrgId != null ? effectiveOrgId : UUID.fromString("00000000-0000-0000-0000-000000000000"))
                    .actorId(userId)
                    .summary("Updated requirement " + saved.getIdentifier())
                    .timestamp(now)
                    .build(), "trace-req-upd-" + saved.getId());
        }
        if (auditService != null) {
            auditService.recordEvent(
                    effectiveOrgId,
                    saved.getWorkspaceId(),
                    userId.toString(),
                    "REQUIREMENT_UPDATED",
                    "REQUIREMENT",
                    saved.getId().toString(),
                    "UPDATE",
                    "SUCCESS",
                    java.util.Map.of("identifier", saved.getIdentifier(), "status", saved.getStatus().name())
            );
        }
        return saved;
    }

    @Transactional
    public void deleteRequirement(UUID organizationId, UUID requirementId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete requirements");
        }
        Requirement req = requirementRepository.findById(requirementId)
                .orElseThrow(() -> new ResourceNotFoundException("Requirement not found: id=" + requirementId));
        Project project = resolveProject(organizationId, req.getProjectId(), userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);

        Instant now = Instant.now();
        req.setDeletedAt(now);
        req.setArchivedAt(now);
        req.setUpdatedAt(now);
        Requirement saved = requirementRepository.save(req);

        UUID effectiveOrgId = project.getOrganizationId();
        if (outboxService != null) {
            outboxService.publish(ProjectLifecycleEvent.builder()
                    .eventType("REQUIREMENT_DELETED")
                    .aggregateType("REQUIREMENT")
                    .aggregateUuid(saved.getId())
                    .projectId(saved.getProjectId())
                    .workspaceId(saved.getWorkspaceId())
                    .organizationId(effectiveOrgId != null ? effectiveOrgId : UUID.fromString("00000000-0000-0000-0000-000000000000"))
                    .actorId(userId)
                    .summary("Soft-deleted requirement " + saved.getIdentifier())
                    .timestamp(now)
                    .build(), "trace-req-del-" + saved.getId());
        }
        if (auditService != null) {
            auditService.recordEvent(
                    effectiveOrgId,
                    saved.getWorkspaceId(),
                    userId.toString(),
                    "REQUIREMENT_DELETED",
                    "REQUIREMENT",
                    saved.getId().toString(),
                    "DELETE",
                    "SUCCESS",
                    java.util.Map.of("identifier", saved.getIdentifier(), "deletedAt", now.toString())
            );
        }
    }

    @Transactional(readOnly = true)
    public Requirement getRequirementById(UUID organizationId, UUID requirementId) {
        return getRequirementById(organizationId, requirementId, null);
    }

    @Transactional(readOnly = true)
    public Requirement getRequirementById(UUID organizationId, UUID requirementId, UUID userId) {
        Requirement req = requirementRepository.findById(requirementId)
                .orElseThrow(() -> new ResourceNotFoundException("Requirement not found: id=" + requirementId));
        resolveProject(organizationId, req.getProjectId(), userId);
        return req;
    }

    @Transactional(readOnly = true)
    public List<Requirement> listRequirements(UUID organizationId, UUID projectId) {
        return listRequirements(organizationId, projectId, null);
    }

    @Transactional(readOnly = true)
    public List<Requirement> listRequirements(UUID organizationId, UUID projectId, UUID userId) {
        Project project = resolveProject(organizationId, projectId, userId);
        UUID effectiveOrgId = project.getOrganizationId();
        if (effectiveOrgId != null) {
            return requirementRepository.findAllByOrganizationIdAndProjectId(effectiveOrgId, projectId);
        }
        return requirementRepository.findAllByProjectId(projectId);
    }

    public Project resolveProject(UUID organizationId, UUID projectId, UUID userId) {
        if (projectId == null) {
            throw new IllegalArgumentException("Project ID is required");
        }
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new ResourceNotFoundException("Project not found: id=" + projectId));

        if (project.getOrganizationId() != null) {
            if (organizationId != null && !organizationId.equals(project.getOrganizationId())) {
                throw new ResourceNotFoundException("Project not found: id=" + projectId + " in org=" + organizationId);
            }
            if (organizationId == null) {
                throw new AccessDeniedException("Access denied: Project belongs to an organization");
            }
        } else {
            if (organizationId != null) {
                throw new ResourceNotFoundException("Project not found: id=" + projectId + " in org=" + organizationId);
            }
            verifyPersonalProjectOwnership(project, userId != null ? userId : com.forgeai.project.infrastructure.security.TenantContext.getUserId());
        }
        return project;
    }

    private void verifyPersonalProjectOwnership(Project project, UUID userId) {
        if (project.getOrganizationId() == null) {
            WorkspaceJpaEntity ws = workspaceRepository.findById(project.getWorkspaceId())
                    .orElseThrow(() -> new ResourceNotFoundException("Workspace not found: id=" + project.getWorkspaceId()));
            if (userId == null || !userId.equals(ws.getOwnerUserId())) {
                throw new AccessDeniedException("Access denied to personal project: " + project.getId());
            }
        }
    }
}
