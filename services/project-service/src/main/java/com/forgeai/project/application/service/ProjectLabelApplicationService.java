package com.forgeai.project.application.service;

import com.forgeai.project.application.command.CreateLabelCommand;
import com.forgeai.project.domain.exception.AccessDeniedException;
import com.forgeai.project.domain.exception.DuplicateResourceException;
import com.forgeai.project.domain.exception.ResourceNotFoundException;
import com.forgeai.project.domain.model.Project;
import com.forgeai.project.domain.model.ProjectLabel;
import com.forgeai.project.domain.repository.ProjectLabelRepository;
import com.forgeai.project.infrastructure.client.IdentityServiceClient;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataWorkspaceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProjectLabelApplicationService {

    private final ProjectLabelRepository projectLabelRepository;
    private final TaskApplicationService taskApplicationService;
    private final SpringDataWorkspaceRepository workspaceRepository;

    @Autowired(required = false)
    private IdentityServiceClient identityServiceClient;

    @Autowired(required = false)
    private AuditService auditService;

    @Transactional
    public ProjectLabel createLabel(UUID organizationId, UUID projectId, UUID userId, CreateLabelCommand command) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to create labels");
        }
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);

        String trimmedName = command.name().trim();
        if (trimmedName.isEmpty()) {
            throw new IllegalArgumentException("Label name cannot be blank");
        }
        if (projectLabelRepository.findByProjectIdAndNameIgnoreCase(projectId, trimmedName).isPresent()) {
            throw new DuplicateResourceException("Label '" + trimmedName + "' already exists in project");
        }

        String color = (command.color() != null && !command.color().isBlank())
                ? command.color().trim()
                : "#64748b";

        ProjectLabel saved = projectLabelRepository.save(ProjectLabel.builder()
                .projectId(project.getId())
                .workspaceId(project.getWorkspaceId())
                .organizationId(project.getOrganizationId())
                .name(trimmedName)
                .color(color)
                .createdAt(Instant.now())
                .build());

        if (auditService != null) {
            auditService.recordEvent(
                    project.getOrganizationId(),
                    project.getWorkspaceId(),
                    userId.toString(),
                    "LABEL_CREATED",
                    "PROJECT_LABEL",
                    saved.getId().toString(),
                    "CREATE",
                    "SUCCESS",
                    Map.of("projectId", projectId.toString(), "name", saved.getName())
            );
        }
        return saved;
    }

    @Transactional(readOnly = true)
    public List<ProjectLabel> listLabels(UUID organizationId, UUID projectId, UUID userId) {
        taskApplicationService.resolveProject(organizationId, projectId, userId);
        return projectLabelRepository.findAllByProjectId(projectId);
    }

    @Transactional
    public void deleteLabel(UUID organizationId, UUID projectId, UUID labelId, UUID userId) {
        if (userId == null) {
            throw new AccessDeniedException("Authenticated user context (X-User-Id) is required to delete labels");
        }
        Project project = taskApplicationService.resolveProject(organizationId, projectId, userId);
        TaskApplicationService.verifyProjectWriteAccess(project, userId, workspaceRepository, identityServiceClient);

        ProjectLabel label = projectLabelRepository.findById(labelId)
                .filter(l -> projectId.equals(l.getProjectId()))
                .orElseThrow(() -> new ResourceNotFoundException("Label not found: id=" + labelId));

        projectLabelRepository.deleteById(label.getId());

        if (auditService != null) {
            auditService.recordEvent(
                    project.getOrganizationId(),
                    project.getWorkspaceId(),
                    userId.toString(),
                    "LABEL_DELETED",
                    "PROJECT_LABEL",
                    label.getId().toString(),
                    "DELETE",
                    "SUCCESS",
                    Map.of("projectId", projectId.toString(), "name", label.getName())
            );
        }
    }
}
