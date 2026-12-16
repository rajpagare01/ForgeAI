package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.service.TestArtifactService;
import com.forgeai.testing.domain.model.ArtifactType;
import com.forgeai.testing.domain.model.TestResultArtifact;
import com.forgeai.testing.infrastructure.security.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class TestArtifactController {

    private final TestArtifactService testArtifactService;

    @PostMapping(value = "/test-runs/{runId}/results/{resultId}/artifacts", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TestResultArtifact> uploadArtifact(
            @PathVariable UUID runId,
            @PathVariable UUID resultId,
            @RequestParam(value = "artifactType", required = false) ArtifactType artifactType,
            @RequestParam("file") MultipartFile file) {
        TestResultArtifact saved = testArtifactService.uploadArtifact(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId,
                resultId,
                artifactType,
                file);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @GetMapping("/test-runs/{runId}/results/{resultId}/artifacts")
    public ResponseEntity<List<TestResultArtifact>> listArtifacts(
            @PathVariable UUID runId,
            @PathVariable UUID resultId) {
        return ResponseEntity.ok(testArtifactService.listArtifacts(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId,
                resultId));
    }

    @GetMapping("/testing/artifacts/{artifactId}/download")
    public ResponseEntity<byte[]> downloadArtifact(@PathVariable UUID artifactId) {
        TestArtifactService.ArtifactDownload download = testArtifactService.downloadArtifact(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                artifactId);

        MediaType mediaType;
        try {
            mediaType = MediaType.parseMediaType(download.metadata().getContentType());
        } catch (Exception e) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(mediaType);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(download.metadata().getFileName(), StandardCharsets.UTF_8)
                .build());
        return ResponseEntity.ok().headers(headers).body(download.bytes());
    }

    @DeleteMapping("/testing/artifacts/{artifactId}")
    public ResponseEntity<Void> deleteArtifact(@PathVariable UUID artifactId) {
        testArtifactService.deleteArtifact(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                artifactId);
        return ResponseEntity.noContent().build();
    }
}
