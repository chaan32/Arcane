package com.arcane.Arcane.web.Admin.controller;

import com.arcane.Arcane.common.Kafka.dto.RankingUpdateRequestResponse;
import com.arcane.Arcane.common.Kafka.dto.DatasetCollectRequestResponse;
import com.arcane.Arcane.common.Kafka.dto.ChampionAnalysisRequestResponse;
import com.arcane.Arcane.common.Kafka.dto.GameDataSyncRequestResponse;
import com.arcane.Arcane.common.Kafka.service.ChampionAnalysisJobStatusService.ChampionAnalysisJobStatus;
import com.arcane.Arcane.common.Kafka.service.DatasetCollectJobStatusService.DatasetCollectJobStatus;
import com.arcane.Arcane.common.Kafka.service.GameDataSyncJobStatusService.GameDataSyncJobStatus;
import com.arcane.Arcane.web.Admin.dto.AdminResponses.*;
import com.arcane.Arcane.web.Admin.dto.ServiceReadiness;
import com.arcane.Arcane.web.Admin.dto.DatabaseInventory;
import com.arcane.Arcane.web.Admin.service.DatabaseInventoryService;
import com.arcane.Arcane.web.Admin.service.AdminDashboardService;
import com.arcane.Arcane.web.Admin.service.ServiceReadinessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminDashboardController {
    private final AdminDashboardService adminDashboardService;
    private final ServiceReadinessService serviceReadinessService;
    private final DatabaseInventoryService databaseInventoryService;

    @GetMapping("/service-readiness")
    public ServiceReadiness serviceReadiness() {
        return serviceReadinessService.check();
    }

    @GetMapping("/database-inventory")
    public ResponseEntity<DatabaseInventory> databaseInventory() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(databaseInventoryService.read());
    }

    @GetMapping("/dashboard")
    public ResponseEntity<Dashboard> dashboard(@RequestParam(defaultValue = "true") boolean includeLogs) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(adminDashboardService.dashboard(includeLogs));
    }

    @GetMapping("/ranking-scheduler")
    public RankingSchedulerStatus rankingSchedulerStatus() {
        return adminDashboardService.rankingSchedulerStatus();
    }

    @PatchMapping("/ranking-scheduler")
    public RankingSchedulerStatus updateRankingScheduler(
            @RequestBody RankingSchedulerToggleRequest request
    ) {
        return adminDashboardService.updateRankingScheduler(request.enabled());
    }

    @GetMapping("/server-status")
    public ServerStatus serverStatus() {
        return adminDashboardService.serverStatus();
    }

    @GetMapping("/logs")
    public Logs logs(
            @RequestParam(defaultValue = "200") int lines,
            @RequestParam(required = false) String fileName,
            @RequestParam(required = false) AdminDashboardService.LogServer server
    ) {
        return adminDashboardService.recentLogs(lines, fileName, server);
    }

    public record RankingSchedulerToggleRequest(boolean enabled) {
    }

    @PostMapping("/ranking-update")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RankingUpdateRequestResponse requestRankingUpdate(Authentication authentication) {
        String jobId = adminDashboardService.requestRankingUpdate(authentication.getName());

        return new RankingUpdateRequestResponse(
                jobId, "랭킹 업데이트 요청을 Kafka로 전송했습니다."
        );
    }

    @PostMapping("/dataset-collection")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DatasetCollectRequestResponse requestDatasetCollection(
            Authentication authentication,
            @RequestBody(required = false) DatasetCollectionRequest request
    ) {
        String jobId = adminDashboardService.requestDatasetCollect(
                authentication.getName(),
                request == null ? null : request.rankingKey(),
                request == null ? null : request.rankerLimit(),
                request == null ? null : request.matchCount(),
                request == null ? null : request.queueId()
        );

        return new DatasetCollectRequestResponse(
                jobId, "상위 랭커 매치 데이터 수집 요청을 Kafka로 전송했습니다."
        );
    }

    public record DatasetCollectionRequest(
            String rankingKey,
            Integer rankerLimit,
            Integer matchCount,
            Integer queueId
    ) {
    }

    @PostMapping("/champion-analysis")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ChampionAnalysisRequestResponse requestChampionAnalysis(Authentication authentication) {
        String jobId = adminDashboardService.requestChampionAnalysis(authentication.getName());

        return new ChampionAnalysisRequestResponse(
                jobId, "챔피언 분석 요청을 Kafka로 전송했습니다."
        );
    }

    @PostMapping("/game-data-sync")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public GameDataSyncRequestResponse requestGameDataSync(Authentication authentication) {
        String jobId = adminDashboardService.requestGameDataSync(authentication.getName());

        return new GameDataSyncRequestResponse(
                jobId, "게임 데이터 동기화 요청을 Kafka로 전송했습니다."
        );
    }

    @GetMapping("/dataset-collection")
    public JobSummary<DatasetCollectJobStatus> datasetCollectionStatus() {
        return adminDashboardService.datasetCollectionStatus();
    }

    @GetMapping("/champion-analysis")
    public JobSummary<ChampionAnalysisJobStatus> championAnalysisStatus() {
        return adminDashboardService.championAnalysisStatus();
    }

    @GetMapping("/game-data-sync")
    public JobSummary<GameDataSyncJobStatus> gameDataSyncStatus() {
        return adminDashboardService.gameDataSyncStatus();
    }

    @GetMapping("/dataset-collection/{jobId}")
    public DatasetCollectJobStatus datasetCollectionJobStatus(@PathVariable String jobId) {
        DatasetCollectJobStatus job = adminDashboardService.datasetCollectionJobStatus(jobId);
        if (job == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "데이터 수집 작업을 찾을 수 없습니다.");
        }
        return job;
    }
}
