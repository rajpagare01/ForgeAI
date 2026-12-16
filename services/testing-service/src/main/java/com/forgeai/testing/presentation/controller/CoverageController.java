package com.forgeai.testing.presentation.controller;

import com.forgeai.testing.application.service.CoverageParserService;
import com.forgeai.testing.domain.model.CoverageFormat;
import com.forgeai.testing.domain.model.CoverageReport;
import com.forgeai.testing.infrastructure.security.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CoverageController {

    private final CoverageParserService coverageParserService;

    @PostMapping(value = "/test-runs/{runId}/coverage", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CoverageReport> uploadCoverageMultipart(
            @PathVariable UUID runId,
            @RequestParam(value = "format", defaultValue = "JACOCO_XML") CoverageFormat format,
            @RequestParam(value = "branch", required = false) String branch,
            @RequestParam("file") MultipartFile file) throws IOException {
        CoverageReport report = coverageParserService.ingestCoverage(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId,
                format,
                branch,
                file.getBytes());
        return ResponseEntity.status(HttpStatus.CREATED).body(report);
    }

    @PostMapping(value = "/test-runs/{runId}/coverage", consumes = {
            MediaType.APPLICATION_XML_VALUE,
            MediaType.TEXT_XML_VALUE,
            MediaType.TEXT_PLAIN_VALUE,
            MediaType.APPLICATION_OCTET_STREAM_VALUE
    })
    public ResponseEntity<CoverageReport> uploadCoverageRaw(
            @PathVariable UUID runId,
            @RequestParam(value = "format", defaultValue = "JACOCO_XML") CoverageFormat format,
            @RequestParam(value = "branch", required = false) String branch,
            @RequestBody byte[] payload) {
        CoverageReport report = coverageParserService.ingestCoverage(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId,
                format,
                branch,
                payload);
        return ResponseEntity.status(HttpStatus.CREATED).body(report);
    }

    @GetMapping("/test-runs/{runId}/coverage")
    public ResponseEntity<CoverageReport> getRunCoverage(@PathVariable UUID runId) {
        return ResponseEntity.ok(coverageParserService.getRunCoverage(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                runId));
    }

    @GetMapping("/testing/coverage/trends")
    public ResponseEntity<List<CoverageParserService.CoverageTrendPoint>> getCoverageTrends(
            @RequestParam(required = false) UUID repositoryId) {
        return ResponseEntity.ok(coverageParserService.getCoverageTrends(
                TenantContext.getWorkspaceId(),
                TenantContext.getOrganizationId(),
                TenantContext.getWorkspaceScope(),
                repositoryId));
    }
}
