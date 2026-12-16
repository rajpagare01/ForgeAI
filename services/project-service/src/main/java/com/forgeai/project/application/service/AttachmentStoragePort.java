package com.forgeai.project.application.service;

import java.util.UUID;

/**
 * Storage abstraction for task attachments (supports local filesystem and S3/blob backends).
 */
public interface AttachmentStoragePort {
    String store(UUID projectId, UUID taskId, UUID attachmentId, String sanitizedFileName, byte[] content);
    byte[] load(String storageKey);
    void delete(String storageKey);
}
