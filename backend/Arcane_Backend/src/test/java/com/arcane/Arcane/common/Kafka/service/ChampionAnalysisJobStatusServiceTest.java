package com.arcane.Arcane.common.Kafka.service;

import com.arcane.Arcane.common.Kafka.dto.ChampionAnalysisCompletedEvent;
import com.arcane.Arcane.common.Kafka.dto.ChampionAnalysisProgressEvent;
import com.arcane.Arcane.common.Kafka.dto.ChampionAnalysisRequestedEvent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChampionAnalysisJobStatusServiceTest {
    @Test
    void reportsAnInterruptedJobAndAcceptsLateCompletionWithoutRegressing() {
        var service = new ChampionAnalysisJobStatusService();
        service.markPublished(new ChampionAnalysisRequestedEvent("job", null, 1L, "raw", 420));
        var progress = new ChampionAnalysisProgressEvent(
                "job", null, "snapshot", 20, "AGGREGATING", null, 10, 1, 10, null, "RUNNING");
        service.markProgress(progress);
        var running = service.latestJob();

        assertThat(service.recentJobs(running.updatedAt().plusMinutes(14)).getFirst().status())
                .isEqualTo("RUNNING");
        var timedOut = service.recentJobs(running.updatedAt().plusMinutes(15)).getFirst();
        assertThat(timedOut.status()).isEqualTo("FAILED");
        assertThat(timedOut.phase()).isEqualTo("TIMED_OUT");
        assertThat(timedOut.message()).contains("Worker");
        assertThat(timedOut.totalParticipants()).isEqualTo(10);

        service.markCompleted(new ChampionAnalysisCompletedEvent(
                "job", null, "snapshot", 10, 1, 10, "16.1", "COMPLETED"));
        service.markProgress(progress);
        assertThat(service.latestJob().status()).isEqualTo("COMPLETED");
    }
}
