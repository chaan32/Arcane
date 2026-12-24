package com.arcane.Arcane.web.Admin.dto;

import com.arcane.Arcane.common.Kafka.service.ChampionAnalysisJobStatusService.ChampionAnalysisJobStatus;
import com.arcane.Arcane.common.Kafka.service.DatasetCollectJobStatusService.DatasetCollectJobStatus;
import com.arcane.Arcane.common.Kafka.service.GameDataSyncJobStatusService.GameDataSyncJobStatus;
import com.arcane.Arcane.common.Kafka.service.RankingUpdateJobStatusService.RankingUpdateJobStatus;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;
import java.util.List;
import com.arcane.Arcane.common.Logging.ReadableActivityLog;

public final class AdminResponses {
    private AdminResponses() {}

    public record Dashboard(RankingSchedulerStatus rankingScheduler,
                            JobSummary<DatasetCollectJobStatus> datasetCollection,
                            JobSummary<ChampionAnalysisJobStatus> championAnalysis,
                            JobSummary<GameDataSyncJobStatus> gameDataSync,
                            ServerStatus serverStatus, Logs logs) {}

    public record RankingSchedulerStatus(boolean enabled, boolean running, int intervalMinutes,
                                         LocalDateTime lastStartedAt, LocalDateTime lastFinishedAt,
                                         String lastTrigger, String lastResult, String lastErrorMessage,
                                         RankingUpdateJobStatus latestWorkerJob,
                                         List<RankingUpdateJobStatus> recentWorkerJobs) {}

    public record JobSummary<T>(T latestJob, List<T> recentJobs) {}

    public record ServerStatus(LocalDateTime generatedAt, long uptimeMs, int availableProcessors,
                               MemoryStatus memory, ThreadStatus threads, CpuStatus cpu,
                               HttpMetrics http, MonitoringLinks monitoring) {}

    public record MemoryStatus(long heapUsedBytes, long heapCommittedBytes, long heapMaxBytes,
                               long nonHeapUsedBytes, long nonHeapCommittedBytes, long nonHeapMaxBytes) {}

    public record ThreadStatus(int live, int daemon, int peak) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CpuStatus(double systemLoadAverage, Double processCpuLoad, Double systemCpuLoad,
                            Long committedVirtualMemoryBytes) {}

    public record HttpMetrics(long requestCount, double averageMs, double maxMs) {}

    public record MonitoringLinks(String healthUrl) {}

    public record Logs(List<LogFile> files, int maxLines, String selectedFileName, String filePath,
                       List<String> lines, List<ReadableActivityLog.Entry> activities, String message) {}

    public record LogFile(String fileName, String filePath, String displayName, String source,
                          String serverName, boolean active, boolean compressed, long sizeBytes,
                          LocalDateTime lastModifiedAt) {}
}
