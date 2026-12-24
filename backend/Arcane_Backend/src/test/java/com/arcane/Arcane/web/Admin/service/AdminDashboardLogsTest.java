package com.arcane.Arcane.web.Admin.service;

import com.arcane.Arcane.common.Kafka.service.ChampionAnalysisJobStatusService;
import com.arcane.Arcane.common.Kafka.service.DatasetCollectJobStatusService;
import com.arcane.Arcane.common.Kafka.service.GameDataSyncJobStatusService;
import com.arcane.Arcane.common.Kafka.service.RankingUpdateJobStatusService;
import com.arcane.Arcane.riot.Ranker.Sheduler.RankerScheduler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

class AdminDashboardLogsTest {
    @TempDir
    Path logDir;

    private AdminDashboardService service() {
        var service = new AdminDashboardService(mock(RankerScheduler.class), new SimpleMeterRegistry(),
                null, null, mock(RankingUpdateJobStatusService.class), null,
                mock(DatasetCollectJobStatusService.class), null, new ChampionAnalysisJobStatusService(),
                null, mock(GameDataSyncJobStatusService.class));
        ReflectionTestUtils.setField(service, "apiLogDir", logDir.toString());
        ReflectionTestUtils.setField(service, "workerLogDir", "");
        return service;
    }

    @Test
    void skipsLogReadsWhenOnlyRefreshingDashboardStatus() {
        var service = spy(service());

        assertThat(service.dashboard(false).logs()).isNull();
        verify(service, never()).recentLogs(200, null);
    }

    @Test
    void keepsFileListsAndActivitiesWithinTheSelectedServerAndFile() throws IOException {
        Files.writeString(logDir.resolve("arcane-api-log.log"), "api-only");
        Files.writeString(logDir.resolve("arcane-worker-log.log"), "worker-only");
        String gatewayFile = "arcane-gateway-log--2026-12-22_01.log";
        Files.writeString(logDir.resolve(gatewayFile),
                "2026-12-22 01:00:00.000 WARN [Gateway] | lane=worker | operation=ids | status=429 | elapsedMs=4");
        Files.writeString(logDir.resolve("arcane-gateway-log--2026-12-22_00.log"),
                "2026-12-22 00:00:00.000 INFO [Gateway] | lane=interactive | operation=detail | status=200 | elapsedMs=9");

        var service = service();
        ReflectionTestUtils.setField(service, "workerLogDir", logDir.toString());
        ReflectionTestUtils.setField(service, "gatewayLogDir", logDir.toString());

        var logs = service.recentLogs(20, gatewayFile, AdminDashboardService.LogServer.GATEWAY);
        assertThat(logs.files()).hasSize(2).allSatisfy(file -> assertThat(file.source()).isEqualTo("gateway"));
        assertThat(logs.lines()).hasSize(1).allSatisfy(line -> assertThat(line).contains("status=429"));
        assertThat(logs.activities()).hasSize(1).allSatisfy(event -> {
            assertThat(event.source()).isEqualTo("gateway");
            assertThat(event.status()).isEqualTo(429);
        });
        assertThat(service.recentLogs(20, null, AdminDashboardService.LogServer.WORKER).lines())
                .containsExactly("worker-only");
        assertThat(service.recentLogs(20, "arcane-api-log.log", AdminDashboardService.LogServer.GATEWAY).lines())
                .isEmpty();
    }

    @Test
    void neverSubstitutesTheCurrentLogForAnUnavailableFile() throws IOException {
        Files.writeString(logDir.resolve("arcane-api-log.log"), "latest log");
        var service = service();

        assertThat(service.recentLogs(20, null).lines()).containsExactly("latest log");
        var response = service.recentLogs(20, "arcane-worker-log.2026-12-21_01.log.gz");

        assertThat(response.selectedFileName()).isEqualTo("arcane-worker-log.2026-12-21_01.log.gz");
        assertThat(response.lines()).isEmpty();
        assertThat(response.files()).hasSize(1);
        assertThat(response.message()).contains("찾을 수 없습니다");
    }
}
