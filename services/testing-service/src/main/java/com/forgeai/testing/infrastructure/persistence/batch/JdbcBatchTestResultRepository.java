package com.forgeai.testing.infrastructure.persistence.batch;

import com.forgeai.testing.domain.model.TestResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Slf4j
@Repository
@RequiredArgsConstructor
public class JdbcBatchTestResultRepository {

    private static final String SQL_INSERT = """
        INSERT INTO test_results (
            id, organization_id, workspace_id, scope, test_run_id, test_case_id, status, duration_ms, error_message, stack_trace, notes, executed_by, step_results_json, attempt_number, is_flaky, failure_fingerprint, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """;

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public List<TestResult> batchInsert(List<TestResult> results, int batchSize) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }

        Instant now = Instant.now();
        for (TestResult r : results) {
            if (r.getId() == null) {
                r.setId(UUID.randomUUID());
            }
            if (r.getCreatedAt() == null) {
                r.setCreatedAt(now);
            }
        }

        jdbcTemplate.batchUpdate(
                SQL_INSERT,
                results,
                batchSize > 0 ? batchSize : 500,
                (ps, r) -> {
                    ps.setObject(1, r.getId());
                    ps.setObject(2, r.getOrganizationId());
                    ps.setObject(3, r.getOrganizationId() != null ? r.getOrganizationId() : r.getWorkspaceId());
                    ps.setString(4, r.getOrganizationId() != null ? "ORGANIZATION" : (r.getScope() != null ? r.getScope() : "PERSONAL"));
                    ps.setObject(5, r.getTestRunId());
                    ps.setObject(6, r.getTestCaseId());
                    ps.setString(7, r.getStatus().name());
                    ps.setLong(8, r.getDurationMs() != null ? r.getDurationMs() : 0L);
                    ps.setString(9, r.getErrorMessage());
                    ps.setString(10, r.getStackTrace());
                    ps.setString(11, r.getNotes());
                    ps.setString(12, r.getExecutedBy());
                    ps.setString(13, r.getStepResultsJson());
                    ps.setInt(14, r.getAttemptNumber() != null ? r.getAttemptNumber() : 1);
                    ps.setBoolean(15, Boolean.TRUE.equals(r.getIsFlaky()));
                    ps.setString(16, r.getFailureFingerprint());
                    ps.setTimestamp(17, Timestamp.from(r.getCreatedAt()));
                }
        );

        log.debug("Batch inserted {} test results using batchSize={}", results.size(), batchSize);
        return results;
    }
}
