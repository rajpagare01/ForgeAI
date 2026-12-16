package com.forgeai.testing.infrastructure.storage;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

@Slf4j
@Component
public class LocalTestArtifactStorageAdapter {

    private final Path rootDir;

    public LocalTestArtifactStorageAdapter(
            @Value("${forgeai.testing.artifacts.storage-dir:${java.io.tmpdir}/forgeai-test-artifacts}") String storageDir) {
        this.rootDir = Paths.get(storageDir).toAbsolutePath().normalize();
    }

    @PostConstruct
    void init() {
        try {
            Files.createDirectories(rootDir);
        } catch (IOException e) {
            throw new IllegalStateException("Could not initialize test artifacts directory: " + rootDir, e);
        }
    }

    public String sanitizeFileName(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            throw new IllegalArgumentException("Artifact filename must not be blank");
        }
        String raw = originalFilename.trim();
        if (raw.contains("..") || raw.contains("/") || raw.contains("\\") || raw.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid artifact filename: path traversal characters are not allowed");
        }
        String sanitized = raw.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (sanitized.isBlank() || sanitized.equals(".") || sanitized.equals("..")) {
            throw new IllegalArgumentException("Invalid artifact filename");
        }
        return sanitized;
    }

    public String store(UUID workspaceId, UUID runId, String safeFileName, byte[] content) {
        String storageKey = workspaceId + "/" + runId + "/" + UUID.randomUUID() + "_" + safeFileName;
        Path target = resolveSafePath(storageKey);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
            return storageKey;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to persist test artifact", e);
        }
    }

    public byte[] load(String storageKey) {
        Path target = resolveSafePath(storageKey);
        if (!Files.exists(target)) {
            throw new IllegalStateException("Artifact file missing from storage");
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read test artifact", e);
        }
    }

    public void deleteQuietly(String storageKey) {
        try {
            Path target = resolveSafePath(storageKey);
            Files.deleteIfExists(target);
        } catch (Exception e) {
            log.warn("Failed to delete artifact file {}: {}", storageKey, e.getMessage());
        }
    }

    public Path resolveSafePath(String storageKey) {
        if (storageKey == null || storageKey.isBlank() || storageKey.contains("..")) {
            throw new IllegalArgumentException("Invalid artifact storage key");
        }
        Path resolved = rootDir.resolve(storageKey).toAbsolutePath().normalize();
        if (!resolved.startsWith(rootDir)) {
            throw new IllegalArgumentException("Path traversal detected for artifact key");
        }
        return resolved;
    }
}
