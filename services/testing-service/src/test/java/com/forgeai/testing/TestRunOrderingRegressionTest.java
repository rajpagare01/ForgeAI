package com.forgeai.testing;

import com.forgeai.testing.application.service.TestRunApplicationService;
import com.forgeai.testing.domain.model.TestRun;
import com.forgeai.testing.domain.model.TestRunStatus;
import com.forgeai.testing.domain.repository.TestCaseRepository;
import com.forgeai.testing.domain.repository.TestResultRepository;
import com.forgeai.testing.domain.repository.TestRunRepository;
import com.forgeai.testing.infrastructure.outbox.OutboxService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TestRunOrderingRegressionTest {

    @Mock
    private TestRunRepository testRunRepository;

    @Mock
    private TestResultRepository testResultRepository;

    @Mock
    private TestCaseRepository testCaseRepository;

    @Mock
    private OutboxService outboxService;

    @Test
    @DisplayName("Bug 5: listTestRuns orders Most Recent First by startedAt with nulls last and deterministic tie-breaker")
    void listTestRunsOrdersMostRecentFirst() {
        TestRunApplicationService service = new TestRunApplicationService(
                testRunRepository, testResultRepository, testCaseRepository, outboxService);

        UUID wsId = UUID.randomUUID();
        UUID repoId = UUID.randomUUID();

        TestRun nov2Failed = TestRun.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000001"))
                .workspaceId(wsId)
                .repositoryId(repoId)
                .runNumber(80)
                .status(TestRunStatus.FAILED)
                .startedAt(Instant.parse("2026-11-02T09:00:00Z"))
                .createdAt(Instant.parse("2026-11-20T12:00:00Z"))
                .build();
        TestRun nov12Passed = TestRun.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000002"))
                .workspaceId(wsId)
                .repositoryId(repoId)
                .runNumber(96)
                .status(TestRunStatus.PASSED)
                .startedAt(Instant.parse("2026-11-12T10:00:00Z"))
                .createdAt(Instant.parse("2026-11-12T10:05:00Z"))
                .build();
        TestRun nov9Passed = TestRun.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000003"))
                .workspaceId(wsId)
                .repositoryId(repoId)
                .runNumber(90)
                .status(TestRunStatus.PASSED)
                .startedAt(Instant.parse("2026-11-09T17:00:00Z"))
                .createdAt(Instant.parse("2026-11-09T17:05:00Z"))
                .build();
        TestRun unknownTimestamp = TestRun.builder()
                .id(UUID.fromString("00000000-0000-0000-0000-000000000004"))
                .workspaceId(wsId)
                .repositoryId(repoId)
                .status(TestRunStatus.PASSED)
                .startedAt(null)
                .createdAt(null)
                .build();

        when(testRunRepository.findAllByWorkspaceIdAndRepositoryId(wsId, repoId))
                .thenReturn(List.of(unknownTimestamp, nov2Failed, nov9Passed, nov12Passed));

        List<TestRun> ordered = service.listTestRuns(wsId, null, repoId, null);
        assertThat(ordered).extracting(TestRun::getId).containsExactly(
                nov12Passed.getId(),
                nov9Passed.getId(),
                nov2Failed.getId(),
                unknownTimestamp.getId()
        );
    }
}
