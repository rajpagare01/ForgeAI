package com.forgeai.project;

import com.forgeai.project.application.service.TraceabilityAggregationService;
import com.forgeai.project.infrastructure.client.dto.RemoteTestRunDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TraceabilityCiTruthfulnessTest {

    @Test
    @DisplayName("Findings 6 & 10: Traceability rejects COMPLETED without success, SKIPPED, NEUTRAL, CANCELLED, and UNVERIFIED test runs")
    void traceabilityDoesNotTreatNonPassingOrUnverifiedConclusionsAsPassing() throws Exception {
        TraceabilityAggregationService service = new TraceabilityAggregationService(
                null, null, null, null, null, null, null, null, null, null, null, null);

        Method isPassing = TraceabilityAggregationService.class.getDeclaredMethod("isPassingTestRun", RemoteTestRunDto.class);
        Method isCompleted = TraceabilityAggregationService.class.getDeclaredMethod("isCompletedTestRun", RemoteTestRunDto.class);
        isPassing.setAccessible(true);
        isCompleted.setAccessible(true);

        UUID runId = UUID.randomUUID();
        for (RemoteTestRunDto nonPassing : new RemoteTestRunDto[]{
                RemoteTestRunDto.builder().id(runId).status("COMPLETED").conclusion(null).build(),
                RemoteTestRunDto.builder().id(runId).status("COMPLETED").conclusion("skipped").build(),
                RemoteTestRunDto.builder().id(runId).status("COMPLETED").conclusion("neutral").build(),
                RemoteTestRunDto.builder().id(runId).status("COMPLETED").conclusion("cancelled").build(),
                RemoteTestRunDto.builder().id(runId).status("SKIPPED").conclusion("skipped").build(),
                RemoteTestRunDto.builder().id(runId).status("NEUTRAL").conclusion("neutral").build(),
                RemoteTestRunDto.builder().id(runId).status("CANCELLED").conclusion("cancelled").build(),
                RemoteTestRunDto.builder().id(runId).status("UNVERIFIED").conclusion(null).build(),
                RemoteTestRunDto.builder().id(runId).status("PASSED").conclusion("skipped").build(),
                RemoteTestRunDto.builder().id(runId).status("PASSED").failedTests(1).build()
        }) {
            assertThat((boolean) isPassing.invoke(service, nonPassing))
                    .as("isPassingTestRun for status=%s conclusion=%s", nonPassing.getStatus(), nonPassing.getConclusion())
                    .isFalse();
        }

        RemoteTestRunDto cancelled = RemoteTestRunDto.builder().id(runId).status("CANCELLED").conclusion("cancelled").build();
        RemoteTestRunDto skipped = RemoteTestRunDto.builder().id(runId).status("SKIPPED").conclusion("skipped").build();
        RemoteTestRunDto unverifiedCompleted = RemoteTestRunDto.builder().id(runId).status("COMPLETED").conclusion(null).build();
        assertThat((boolean) isCompleted.invoke(service, cancelled)).isFalse();
        assertThat((boolean) isCompleted.invoke(service, skipped)).isFalse();
        assertThat((boolean) isCompleted.invoke(service, unverifiedCompleted)).isFalse();

        RemoteTestRunDto verifiedPass = RemoteTestRunDto.builder().id(runId).status("PASSED").conclusion("success").failedTests(0).build();
        RemoteTestRunDto legacyCompletedSuccess = RemoteTestRunDto.builder().id(runId).status("COMPLETED").conclusion("success").failedTests(0).build();
        RemoteTestRunDto failed = RemoteTestRunDto.builder().id(runId).status("FAILED").conclusion("failure").failedTests(2).build();
        assertThat((boolean) isPassing.invoke(service, verifiedPass)).isTrue();
        assertThat((boolean) isPassing.invoke(service, legacyCompletedSuccess)).isTrue();
        assertThat((boolean) isCompleted.invoke(service, verifiedPass)).isTrue();
        assertThat((boolean) isCompleted.invoke(service, failed)).isTrue();
    }
}
