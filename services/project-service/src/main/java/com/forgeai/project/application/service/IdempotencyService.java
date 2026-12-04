package com.forgeai.project.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.project.domain.exception.DuplicateResourceException;
import com.forgeai.project.infrastructure.persistence.entity.IdempotencyRecordJpaEntity;
import com.forgeai.project.infrastructure.persistence.repository.SpringDataIdempotencyRecordRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Provides persistent Idempotency-Key deduplication for project, requirement,
 * task, and repository-link creation endpoints across retries, double-clicks, and
 * client timeouts after server commit.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private final SpringDataIdempotencyRecordRepository idempotencyRecordRepository;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    public <T> T executeIdempotent(
            String scopeKey,
            String operation,
            String rawIdempotencyKey,
            Object requestPayload,
            Class<T> responseType,
            int createdStatus,
            Supplier<T> creator) {
        if (rawIdempotencyKey == null || rawIdempotencyKey.isBlank()) {
            return creator.get();
        }
        String idempotencyKey = rawIdempotencyKey.trim();
        if (idempotencyKey.length() > 255) {
            idempotencyKey = idempotencyKey.substring(0, 255);
        }
        String effectiveScope = (scopeKey == null || scopeKey.isBlank()) ? "global" : scopeKey;
        String requestHash = hashPayload(requestPayload);

        Optional<IdempotencyRecordJpaEntity> existing =
                idempotencyRecordRepository.findByScopeKeyAndOperationAndIdempotencyKey(
                        effectiveScope, operation, idempotencyKey);
        if (existing.isPresent()) {
            return replayOrRejectConflict(existing.get(), requestHash, responseType, operation, idempotencyKey);
        }

        final String finalKey = idempotencyKey;
        try {
            return executeInTransaction(() -> {
                Optional<IdempotencyRecordJpaEntity> inTxExisting =
                        idempotencyRecordRepository.findByScopeKeyAndOperationAndIdempotencyKey(
                                effectiveScope, operation, finalKey);
                if (inTxExisting.isPresent()) {
                    return replayOrRejectConflict(inTxExisting.get(), requestHash, responseType, operation, finalKey);
                }

                T created = creator.get();
                String json = serializeResponse(created);
                idempotencyRecordRepository.saveAndFlush(IdempotencyRecordJpaEntity.builder()
                        .id(UUID.randomUUID())
                        .scopeKey(effectiveScope)
                        .operation(operation)
                        .idempotencyKey(finalKey)
                        .requestHash(requestHash)
                        .httpStatus(createdStatus)
                        .responseJson(json)
                        .createdAt(Instant.now())
                        .build());
                return created;
            });
        } catch (DataIntegrityViolationException raceEx) {
            Optional<IdempotencyRecordJpaEntity> racedWinner = findInNewReadTransaction(effectiveScope, operation, finalKey);
            if (racedWinner.isPresent()) {
                return replayOrRejectConflict(racedWinner.get(), requestHash, responseType, operation, finalKey);
            }
            throw raceEx;
        }
    }

    private <T> T replayOrRejectConflict(
            IdempotencyRecordJpaEntity record,
            String requestHash,
            Class<T> responseType,
            String operation,
            String idempotencyKey) {
        if (!requestHash.equals(record.getRequestHash())) {
            throw new DuplicateResourceException(
                    "Idempotency-Key '" + idempotencyKey + "' was already used for " + operation + " with a different payload.");
        }
        try {
            log.info("Idempotent replay hit: operation={}, key={}", operation, idempotencyKey);
            return objectMapper.readValue(record.getResponseJson(), responseType);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize cached idempotency response for " + operation, e);
        }
    }

    private <T> T executeInTransaction(Supplier<T> supplier) {
        if (transactionManager == null) {
            return supplier.get();
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        return template.execute(status -> supplier.get());
    }

    private Optional<IdempotencyRecordJpaEntity> findInNewReadTransaction(
            String scopeKey, String operation, String idempotencyKey) {
        if (transactionManager == null) {
            return idempotencyRecordRepository.findByScopeKeyAndOperationAndIdempotencyKey(
                    scopeKey, operation, idempotencyKey);
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.setReadOnly(true);
        return template.execute(status -> idempotencyRecordRepository.findByScopeKeyAndOperationAndIdempotencyKey(
                scopeKey, operation, idempotencyKey));
    }

    private String hashPayload(Object payload) {
        try {
            String canonical = payload == null ? "" : objectMapper.writeValueAsString(payload);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to hash request payload for idempotency check", e);
        }
    }

    private String serializeResponse(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize response for idempotency storage", e);
        }
    }
}
