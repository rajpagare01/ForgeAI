package com.forgeai.testing.application.service;

import com.forgeai.testing.domain.exception.ResourceNotFoundException;
import com.forgeai.testing.domain.model.*;
import com.forgeai.testing.domain.repository.TestResultArtifactRepository;
import com.forgeai.testing.domain.repository.TestResultRepository;
import com.forgeai.testing.domain.repository.TestRunRepository;
import com.forgeai.testing.infrastructure.storage.LocalTestArtifactStorageAdapter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TestArtifactService {

    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            ".exe", ".bat", ".cmd", ".sh", ".ps1", ".dll", ".msi", ".com", ".scr", ".vbs"
    );

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/png", "image/jpeg", "image/webp", "image/gif",
            "application/zip", "application/x-zip-compressed",
            "application/json", "text/plain", "text/html",
            "video/webm", "video/mp4", "application/octet-stream"
    );

    private final TestResultArtifactRepository artifactRepository;
    private final TestRunRepository testRunRepository;
    private final TestResultRepository testResultRepository;
    private final LocalTestArtifactStorageAdapter storageAdapter;
    private final TenantScopeHelper tenantScopeHelper;
    private final AuditService auditService;

    @Value("${forgeai.testing.artifacts.max-size-bytes:26214400}")
    private long maxSizeBytes = 26_214_400L;

    @Transactional
    public TestResultArtifact uploadArtifact(UUID workspaceId, UUID organizationId, String scope,
                                             UUID runId, UUID resultId, ArtifactType artifactType,
                                             MultipartFile file) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Artifact file must not be empty");
        }
        if (file.getSize() > maxSizeBytes) {
            throw new IllegalArgumentException("Artifact exceeds maximum allowed size of 25MB");
        }

        testRunRepository.findByIdAndWorkspaceId(runId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));

        boolean resultExistsInRun = testResultRepository.findAllByWorkspaceIdAndTestRunId(tenant.effectiveWorkspaceId(), runId)
                .stream()
                .anyMatch(r -> resultId.equals(r.getId()));
        if (!resultExistsInRun) {
            throw new ResourceNotFoundException("Test result not found in run: " + resultId);
        }

        String safeFileName = storageAdapter.sanitizeFileName(file.getOriginalFilename());
        String lowerName = safeFileName.toLowerCase(Locale.ROOT);
        for (String ext : BLOCKED_EXTENSIONS) {
            if (lowerName.endsWith(ext)) {
                throw new IllegalArgumentException("Unsupported executable artifact file extension: " + ext);
            }
        }

        String contentType = file.getContentType() != null && !file.getContentType().isBlank()
                ? file.getContentType().trim().toLowerCase(Locale.ROOT)
                : "application/octet-stream";
        if (!ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("Unsupported artifact content type: " + contentType);
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("Unable to read uploaded artifact bytes", e);
        }

        String storageKey = storageAdapter.store(tenant.effectiveWorkspaceId(), runId, safeFileName, bytes);
        ArtifactType effectiveType = artifactType != null ? artifactType : inferType(lowerName, contentType);

        TestResultArtifact saved = artifactRepository.save(TestResultArtifact.builder()
                .workspaceId(tenant.effectiveWorkspaceId())
                .organizationId(tenant.organizationId())
                .scope(tenant.scope())
                .testRunId(runId)
                .testResultId(resultId)
                .artifactType(effectiveType)
                .fileName(safeFileName)
                .contentType(contentType)
                .sizeBytes((long) bytes.length)
                .storageKey(storageKey)
                .createdAt(Instant.now())
                .build());

        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.artifact.uploaded",
                "TEST_ARTIFACT",
                saved.getId().toString(),
                "UPLOAD_ARTIFACT",
                "SUCCESS",
                Map.of("fileName", safeFileName, "sizeBytes", saved.getSizeBytes(), "type", effectiveType.name())
        );
        return saved;
    }

    @Transactional(readOnly = true)
    public List<TestResultArtifact> listArtifacts(UUID workspaceId, UUID organizationId, String scope,
                                                  UUID runId, UUID resultId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        testRunRepository.findByIdAndWorkspaceId(runId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test run not found: " + runId));
        return artifactRepository.findAllByWorkspaceIdAndTestRunIdAndTestResultId(
                tenant.effectiveWorkspaceId(), runId, resultId);
    }

    public record ArtifactDownload(TestResultArtifact metadata, byte[] bytes) {}

    @Transactional(readOnly = true)
    public ArtifactDownload downloadArtifact(UUID workspaceId, UUID organizationId, String scope, UUID artifactId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestResultArtifact artifact = artifactRepository.findByIdAndWorkspaceId(artifactId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test artifact not found: " + artifactId));
        byte[] content = storageAdapter.load(artifact.getStorageKey());
        return new ArtifactDownload(artifact, content);
    }

    @Transactional
    public void deleteArtifact(UUID workspaceId, UUID organizationId, String scope, UUID artifactId) {
        TenantScopeHelper.TenantScope tenant = tenantScopeHelper.resolve(workspaceId, organizationId, scope);
        TestResultArtifact artifact = artifactRepository.findByIdAndWorkspaceId(artifactId, tenant.effectiveWorkspaceId())
                .orElseThrow(() -> new ResourceNotFoundException("Test artifact not found: " + artifactId));
        storageAdapter.deleteQuietly(artifact.getStorageKey());
        artifactRepository.deleteById(artifact.getId());
        auditService.recordEvent(
                tenant.organizationId(),
                tenant.actorUserId(),
                "testing.artifact.deleted",
                "TEST_ARTIFACT",
                artifactId.toString(),
                "DELETE_ARTIFACT",
                "SUCCESS",
                Map.of("fileName", artifact.getFileName())
        );
    }

    private ArtifactType inferType(String lowerName, String contentType) {
        if (contentType.startsWith("image/")) return ArtifactType.SCREENSHOT;
        if (contentType.startsWith("video/")) return ArtifactType.VIDEO;
        if (lowerName.endsWith(".zip")) return ArtifactType.TRACE_ZIP;
        if (lowerName.endsWith(".har")) return ArtifactType.HAR;
        if (lowerName.endsWith(".log") || lowerName.endsWith(".txt")) return ArtifactType.CONSOLE_LOG;
        return ArtifactType.OTHER;
    }
}
