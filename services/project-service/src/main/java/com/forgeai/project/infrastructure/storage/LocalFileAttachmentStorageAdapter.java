package com.forgeai.project.infrastructure.storage;

import com.forgeai.project.application.service.AttachmentStoragePort;
import com.forgeai.project.domain.exception.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

@Service
public class LocalFileAttachmentStorageAdapter implements AttachmentStoragePort {

    private final Path rootDir;

    public LocalFileAttachmentStorageAdapter(
            @Value("${forgeai.attachments.storage-dir:${java.io.tmpdir}/forgeai-attachments}") String storageDir) {
        this.rootDir = Paths.get(storageDir).toAbsolutePath().normalize();
    }

    @Override
    public String store(UUID projectId, UUID taskId, UUID attachmentId, String sanitizedFileName, byte[] content) {
        String storageKey = projectId + "/" + taskId + "/" + attachmentId + "_" + sanitizedFileName;
        Path target = resolveSafePath(storageKey);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
            return storageKey;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to persist task attachment to storage", ex);
        }
    }

    @Override
    public byte[] load(String storageKey) {
        Path target = resolveSafePath(storageKey);
        if (!Files.exists(target)) {
            throw new ResourceNotFoundException("Attachment binary not found");
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read task attachment from storage", ex);
        }
    }

    @Override
    public void delete(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        Path target = resolveSafePath(storageKey);
        try {
            Files.deleteIfExists(target);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to delete task attachment from storage", ex);
        }
    }

    private Path resolveSafePath(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            throw new IllegalArgumentException("Attachment storage key cannot be blank");
        }
        Path resolved = rootDir.resolve(storageKey).normalize();
        if (!resolved.startsWith(rootDir)) {
            throw new IllegalArgumentException("Invalid attachment storage path");
        }
        return resolved;
    }
}
