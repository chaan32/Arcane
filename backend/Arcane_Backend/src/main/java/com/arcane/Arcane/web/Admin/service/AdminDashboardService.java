package com.arcane.Arcane.web.Admin.service;

import com.arcane.Arcane.common.Kafka.service.ChampionAnalysisJobStatusService.ChampionAnalysisJobStatus;
import com.arcane.Arcane.common.Kafka.service.DatasetCollectJobStatusService.DatasetCollectJobStatus;
import com.arcane.Arcane.common.Kafka.service.GameDataSyncJobStatusService.GameDataSyncJobStatus;
import com.arcane.Arcane.web.Admin.dto.AdminResponses.*;
import com.arcane.Arcane.common.Kafka.producer.DatasetCollectProducer;
import com.arcane.Arcane.common.Kafka.producer.ChampionAnalysisProducer;
import com.arcane.Arcane.common.Kafka.producer.GameDataSyncProducer;
import com.arcane.Arcane.common.Kafka.producer.RankingUpdateProducer;
import com.arcane.Arcane.common.Kafka.service.ChampionAnalysisJobStatusService;
import com.arcane.Arcane.common.Kafka.service.DatasetCollectJobStatusService;
import com.arcane.Arcane.common.Kafka.service.GameDataSyncJobStatusService;
import com.arcane.Arcane.common.Kafka.service.RankingUpdateJobStatusService;
import com.arcane.Arcane.common.Logging.ApiLogSupport;
import com.arcane.Arcane.common.Logging.ReadableActivityLog;
import com.arcane.Arcane.riot.Ranker.Sheduler.RankerScheduler;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.service.UserService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminDashboardService {
    private static final int DEFAULT_LOG_LINES = 200;
    private static final int MAX_LOG_LINES = 500;
    private static final String API_LOG_FILE_NAME = "arcane-api-log.log";
    private static final String WORKER_LOG_FILE_NAME = "arcane-worker-log.log";
    private static final String API_LOG_PREFIX = "arcane-api-log";
    private static final String WORKER_LOG_PREFIX = "arcane-worker-log";
    private static final String GATEWAY_LOG_PREFIX = "arcane-gateway-log";

    public enum LogServer { API, WORKER, GATEWAY }
    private static final DateTimeFormatter ROLLED_LOG_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH");
    private static final DateTimeFormatter LOG_LABEL_FORMATTER = DateTimeFormatter.ofPattern("yyyy년 M월 d일 HH시");

    private final RankerScheduler rankerScheduler;
    private final MeterRegistry meterRegistry;
    private final UserService userService;
    private final RankingUpdateProducer rankingUpdateProducer;
    private final RankingUpdateJobStatusService rankingUpdateJobStatusService;
    private final DatasetCollectProducer datasetCollectProducer;
    private final DatasetCollectJobStatusService datasetCollectJobStatusService;
    private final ChampionAnalysisProducer championAnalysisProducer;
    private final ChampionAnalysisJobStatusService championAnalysisJobStatusService;
    private final GameDataSyncProducer gameDataSyncProducer;
    private final GameDataSyncJobStatusService gameDataSyncJobStatusService;

    @Value("${arcane.admin.api-log-dir:logs}")
    private String apiLogDir;

    @Value("${arcane.admin.worker-log-dir:../../worker/logs}")
    private String workerLogDir;

    @Value("${arcane.admin.gateway-log-dir:../../gateway/logs}")
    private String gatewayLogDir;


    public String requestRankingUpdate(String loginId) {
        User user = userService.getCurrentUser(loginId);
        String jobId = rankingUpdateProducer.requestRankingUpdate(user.getId());

        log.warn(ApiLogSupport.api(
                "관리자 랭킹 갱신",
                "AdminDashboardService.requestRankingUpdate",
                "Kafka 발행 완료",
                "requestedBy=" + user.getId() + " | jobId=" + jobId
        ));

        return jobId;
    }

    public String requestDatasetCollect(
            String loginId,
            String rankingKey,
            Integer rankerLimit,
            Integer matchCount,
            Integer queueId
    ) {
        User user = userService.getCurrentUser(loginId);
        String jobId = datasetCollectProducer.requestDatasetCollect(
                user.getId(),
                rankingKey,
                rankerLimit,
                matchCount,
                queueId
        );

        log.warn(ApiLogSupport.api(
                "관리자 데이터 수집",
                "AdminDashboardService.requestDatasetCollect",
                "Kafka 발행 완료",
                "requestedBy=" + user.getId()
                        + " | jobId=" + jobId
                        + " | rankingKey=" + rankingKey
                        + " | rankerLimit=" + rankerLimit
                        + " | matchCount=" + matchCount
                        + " | queueId=" + queueId
        ));

        return jobId;
    }

    public String requestChampionAnalysis(String loginId) {
        User user = userService.getCurrentUser(loginId);
        String jobId = championAnalysisProducer.requestChampionAnalysis(user.getId());

        log.warn(ApiLogSupport.api(
                "관리자 챔피언 분석",
                "AdminDashboardService.requestChampionAnalysis",
                "Kafka 발행 완료",
                "requestedBy=" + user.getId() + " | jobId=" + jobId
        ));

        return jobId;
    }

    public String requestGameDataSync(String loginId) {
        User user = userService.getCurrentUser(loginId);
        String jobId = gameDataSyncProducer.requestGameDataSync(user.getId());

        log.warn(ApiLogSupport.api(
                "관리자 게임 데이터 동기화",
                "AdminDashboardService.requestGameDataSync",
                "Kafka 발행 완료",
                "requestedBy=" + user.getId() + " | jobId=" + jobId
        ));

        return jobId;
    }

    public Dashboard dashboard(boolean includeLogs) {
        Dashboard response = new Dashboard(rankingSchedulerStatus(), datasetCollectionStatus(),
                championAnalysisStatus(), gameDataSyncStatus(), serverStatus(),
                includeLogs ? recentLogs(DEFAULT_LOG_LINES, null) : null);
        log.info(ApiLogSupport.api(
                "관리자 대시보드",
                "AdminDashboardService.dashboard",
                "조회 완료",
                "includeLogs=" + includeLogs
        ));
        return response;
    }

    public RankingSchedulerStatus updateRankingScheduler(boolean enabled) {
        rankerScheduler.setAutomaticRankingUpdateEnabled(enabled);
        log.warn(ApiLogSupport.api(
                "랭킹 스케줄러",
                "AdminDashboardService.updateRankingScheduler",
                "상태 변경",
                "enabled=" + enabled
        ));
        return rankingSchedulerStatus();
    }

    public RankingSchedulerStatus rankingSchedulerStatus() {
        return new RankingSchedulerStatus(
                rankerScheduler.isAutomaticRankingUpdateEnabled(),
                rankerScheduler.isRankingUpdateRunning(), rankerScheduler.getIntervalMinutes(),
                rankerScheduler.getLastStartedAt(), rankerScheduler.getLastFinishedAt(),
                rankerScheduler.getLastTrigger(), rankerScheduler.getLastResult(),
                rankerScheduler.getLastErrorMessage(), rankingUpdateJobStatusService.latestJob(),
                rankingUpdateJobStatusService.recentJobs());
    }

    public JobSummary<DatasetCollectJobStatus> datasetCollectionStatus() {
        return new JobSummary<>(datasetCollectJobStatusService.latestJob(), datasetCollectJobStatusService.recentJobs());
    }

    public DatasetCollectJobStatus datasetCollectionJobStatus(String jobId) {
        return datasetCollectJobStatusService.findJob(jobId);
    }

    public JobSummary<ChampionAnalysisJobStatus> championAnalysisStatus() {
        return new JobSummary<>(championAnalysisJobStatusService.latestJob(), championAnalysisJobStatusService.recentJobs());
    }

    public JobSummary<GameDataSyncJobStatus> gameDataSyncStatus() {
        return new JobSummary<>(gameDataSyncJobStatusService.latestJob(), gameDataSyncJobStatusService.recentJobs());
    }

    public ServerStatus serverStatus() {
        Runtime runtime = Runtime.getRuntime();
        MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heap = memoryMXBean.getHeapMemoryUsage();
        MemoryUsage nonHeap = memoryMXBean.getNonHeapMemoryUsage();
        ThreadMXBean threadMXBean = ManagementFactory.getThreadMXBean();

        return new ServerStatus(LocalDateTime.now(), ManagementFactory.getRuntimeMXBean().getUptime(),
                runtime.availableProcessors(), memoryStatus(heap, nonHeap), threadStatus(threadMXBean),
                cpuStatus(), httpStatus(), new MonitoringLinks("/actuator/health"));
    }

    public Logs recentLogs(int lines, String fileName) {
        return recentLogs(lines, fileName, null);
    }

    public Logs recentLogs(int lines, String fileName, LogServer server) {
        int safeLines = Math.max(1, Math.min(lines, MAX_LOG_LINES));
        List<Path> logFiles = logDirectories(server).stream()
                .flatMap(dir -> listLogFilePaths(dir).stream())
                .filter(path -> server == null || logServer(path.getFileName().toString()) == server)
                .sorted(Comparator.comparing(this::isActiveLogFile).reversed()
                        .thenComparing(this::lastModifiedAt, Comparator.reverseOrder()))
                .toList();
        List<LogFile> logFileInfos = logFiles.stream()
                .map(this::logFileInfo)
                .toList();
        Optional<Path> selectedLogFile = findSelectedLogFile(logFiles, fileName);

        if (selectedLogFile.isEmpty()) {
            if (fileName != null && !fileName.isBlank()) {
                return new Logs(logFileInfos, MAX_LOG_LINES, fileName, fileName, List.of(), List.of(),
                        "선택한 로그 파일을 찾을 수 없습니다. 목록에서 다른 파일을 선택해 주세요.");
            }
            log.warn(ApiLogSupport.api(
                    "관리자 로그 조회",
                    "AdminDashboardService.recentLogs",
                    "파일 없음",
                    "logDirs=" + logDirectoryLabel(server)
            ));
            return new Logs(logFileInfos, MAX_LOG_LINES, null, logDirectoryLabel(server), List.of(), List.of(),
                    "아직 로그 파일이 생성되지 않았습니다.");
        }

        Path selectedPath = selectedLogFile.get();
        Path absolutePath = selectedPath.toAbsolutePath().normalize();
        String selectedName = selectedPath.getFileName().toString();

        try {
            List<String> allLines = readLogLines(selectedPath);
            int fromIndex = Math.max(0, allLines.size() - safeLines);
            List<String> selectedLines = allLines.subList(fromIndex, allLines.size());
            log.info(ApiLogSupport.api(
                    "관리자 로그 조회",
                    "AdminDashboardService.recentLogs",
                    "조회 완료",
                    "fileName=" + selectedPath.getFileName()
                            + " | requestedLines=" + lines
                            + " | returnedLines=" + (allLines.size() - fromIndex)
            ));
            return new Logs(logFileInfos, MAX_LOG_LINES, selectedName, absolutePath.toString(),
                    selectedLines, readableActivities(allLines, logSource(selectedName)), "OK");
        } catch (Exception e) {
            log.error(ApiLogSupport.api(
                            "관리자 로그 조회",
                            "AdminDashboardService.recentLogs",
                            "조회 실패",
                            "fileName=" + selectedPath.getFileName() + " | reason=" + e.getMessage()
                    ),
                    e
            );
            return new Logs(logFileInfos, MAX_LOG_LINES, selectedName, absolutePath.toString(),
                    List.of(), List.of(), "로그 파일을 읽지 못했습니다.");
        }
    }

    private List<ReadableActivityLog.Entry> readableActivities(List<String> lines, String source) {
        List<ReadableActivityLog.Entry> activities = new ArrayList<>();
        for (int i = lines.size() - 1; i >= 0 && activities.size() < MAX_LOG_LINES; i--) {
            ReadableActivityLog.parse(lines.get(i), source).ifPresent(activities::add);
        }
        return activities.reversed();
    }

    private List<Path> listLogFilePaths(Path logDir) {
        if (!Files.isDirectory(logDir)) {
            return List.of();
        }

        try (Stream<Path> stream = Files.list(logDir)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(this::isSupportedLogFile)
                    .toList();
        } catch (Exception e) {
            log.error(ApiLogSupport.api(
                            "관리자 로그 조회",
                            "AdminDashboardService.listLogFilePaths",
                            "파일 목록 실패",
                            "logDir=" + logDir.toAbsolutePath().normalize() + " | reason=" + e.getMessage()
                    ),
                    e
            );
            return List.of();
        }
    }

    private boolean isSupportedLogFile(Path path) {
        String fileName = path.getFileName().toString();
        boolean supportedExtension = fileName.endsWith(".log") || fileName.endsWith(".log.gz");
        boolean supportedPrefix = Stream.of(API_LOG_PREFIX, WORKER_LOG_PREFIX, GATEWAY_LOG_PREFIX)
                .anyMatch(prefix -> fileName.equals(prefix + ".log") || fileName.startsWith(prefix + "--"));
        return supportedExtension && supportedPrefix;
    }

    private List<Path> logDirectories(LogServer server) {
        Stream<String> directories = server == null
                ? Stream.of(apiLogDir, workerLogDir, gatewayLogDir)
                : Stream.of(switch (server) {
                    case API -> apiLogDir;
                    case WORKER -> workerLogDir;
                    case GATEWAY -> gatewayLogDir;
                });
        return directories.filter(path -> path != null && !path.isBlank())
                .map(Paths::get)
                .map(Path::toAbsolutePath)
                .map(Path::normalize)
                .distinct()
                .toList();
    }

    private String logDirectoryLabel(LogServer server) {
        return logDirectories(server).stream()
                .map(Path::toString)
                .collect(java.util.stream.Collectors.joining(" | "));
    }

    Optional<Path> currentLogFile(LogServer server) {
        String fileName = currentLogFileName(server);
        return logDirectories(server).stream()
                .map(directory -> directory.resolve(fileName))
                .filter(Files::isRegularFile)
                .findFirst();
    }

    private boolean isActiveLogFile(Path path) {
        String fileName = path.getFileName().toString();
        return fileName.equals(currentLogFileName(logServer(fileName)));
    }

    private String currentLogFileName(LogServer server) {
        return switch (server) {
            case API -> API_LOG_FILE_NAME;
            case WORKER -> WORKER_LOG_FILE_NAME;
            case GATEWAY -> GATEWAY_LOG_PREFIX + "--"
                    + LocalDateTime.now(ZoneId.of("UTC")).format(ROLLED_LOG_FORMATTER) + ".log";
        };
    }

    private LogServer logServer(String fileName) {
        if (fileName.startsWith(WORKER_LOG_PREFIX)) return LogServer.WORKER;
        if (fileName.startsWith(GATEWAY_LOG_PREFIX)) return LogServer.GATEWAY;
        return LogServer.API;
    }

    private String logSource(String fileName) {
        return logServer(fileName).name().toLowerCase(java.util.Locale.ROOT);
    }

    private String logServerName(String fileName) {
        return switch (logServer(fileName)) {
            case API -> "API 서버";
            case WORKER -> "Worker 서버";
            case GATEWAY -> "Riot Match Gateway";
        };
    }

    private Optional<Path> findSelectedLogFile(List<Path> logFiles, String fileName) {
        if (logFiles.isEmpty()) {
            return Optional.empty();
        }

        if (fileName == null || fileName.isBlank()) {
            return Optional.of(logFiles.get(0));
        }

        String selectedFileName = Paths.get(fileName).getFileName().toString();
        return logFiles.stream()
                .filter(path -> path.getFileName().toString().equals(selectedFileName))
                .findFirst();
    }

    private LogFile logFileInfo(Path path) {
        String fileName = path.getFileName().toString();
        return new LogFile(fileName, path.toAbsolutePath().normalize().toString(),
                logDisplayName(fileName), logSource(fileName), logServerName(fileName),
                isActiveLogFile(path), fileName.endsWith(".gz"), fileSize(path), lastModifiedAt(path));
    }

    private String logDisplayName(String fileName) {
        if (fileName.equals(API_LOG_FILE_NAME)) {
            return "API 서버 현재 로그";
        }

        if (fileName.equals(WORKER_LOG_FILE_NAME)) {
            return "WORKER 서버 현재 로그";
        }

        int startIndex = fileName.indexOf("--");
        int endIndex = fileName.indexOf(".log");
        if (startIndex >= 0 && endIndex > startIndex) {
            String dateToken = fileName.substring(startIndex + 2, endIndex);
            try {
                String timezone = logServer(fileName) == LogServer.GATEWAY ? " (UTC)" : "";
                return LocalDateTime.parse(dateToken, ROLLED_LOG_FORMATTER).format(LOG_LABEL_FORMATTER) + timezone;
            } catch (Exception ignored) {
                return fileName;
            }
        }

        return fileName;
    }

    private List<String> readLogLines(Path path) throws Exception {
        if (path.getFileName().toString().endsWith(".gz")) {
            List<String> lines = new ArrayList<>();
            try (
                    GZIPInputStream gzipInputStream = new GZIPInputStream(Files.newInputStream(path));
                    BufferedReader reader = new BufferedReader(new InputStreamReader(gzipInputStream, StandardCharsets.UTF_8))
            ) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(line);
                }
            }
            return lines;
        }

        return Files.readAllLines(path, StandardCharsets.UTF_8);
    }

    private LocalDateTime lastModifiedAt(Path path) {
        try {
            return LocalDateTime.ofInstant(Files.getLastModifiedTime(path).toInstant(), ZoneId.systemDefault());
        } catch (Exception e) {
            return LocalDateTime.MIN;
        }
    }

    private long fileSize(Path path) {
        try {
            return Files.size(path);
        } catch (Exception e) {
            return 0L;
        }
    }

    private MemoryStatus memoryStatus(MemoryUsage heap, MemoryUsage nonHeap) {
        return new MemoryStatus(heap.getUsed(), heap.getCommitted(), heap.getMax(),
                nonHeap.getUsed(), nonHeap.getCommitted(), nonHeap.getMax());
    }

    private ThreadStatus threadStatus(ThreadMXBean threads) {
        return new ThreadStatus(threads.getThreadCount(), threads.getDaemonThreadCount(), threads.getPeakThreadCount());
    }

    private CpuStatus cpuStatus() {
        var osBean = ManagementFactory.getOperatingSystemMXBean();
        double loadAverage = osBean.getSystemLoadAverage();
        if (osBean instanceof com.sun.management.OperatingSystemMXBean extendedOsBean) {
            return new CpuStatus(loadAverage, extendedOsBean.getProcessCpuLoad(), extendedOsBean.getCpuLoad(),
                    extendedOsBean.getCommittedVirtualMemorySize());
        }
        return new CpuStatus(loadAverage, null, null, null);
    }

    private HttpMetrics httpStatus() {
        Collection<Timer> timers = meterRegistry.find("http.server.requests").timers();
        long requestCount = timers.stream()
                .mapToLong(Timer::count)
                .sum();
        double totalMs = timers.stream()
                .mapToDouble(timer -> timer.totalTime(TimeUnit.MILLISECONDS))
                .sum();
        double maxMs = timers.stream()
                .mapToDouble(timer -> timer.max(TimeUnit.MILLISECONDS))
                .max()
                .orElse(0);

        return new HttpMetrics(requestCount, requestCount == 0 ? 0 : totalMs / requestCount, maxMs);
    }
}
