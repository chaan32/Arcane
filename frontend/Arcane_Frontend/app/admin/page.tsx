"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import type { ReactNode } from "react";
import { useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { Client } from "@stomp/stompjs";
import { getAuthToken } from "@/lib/auth";
import { getStompSocketUrl } from "@/services/chatStompClient";
import {
  Activity,
  AlertCircle,
  BarChart3,
  Cpu,
  Database,
  FileText,
  Gauge,
  Loader2,
  RefreshCw,
  Server,
  ShieldCheck,
  ToggleLeft,
  ToggleRight,
} from "lucide-react";
import { DatabaseInventoryPanel } from "@/components/admin/DatabaseInventoryPanel";
import { ServiceReadinessPanel } from "@/components/admin/ServiceReadinessPanel";
import { useAuth } from "@/hooks/useAuth";
import { getApiUrl } from "@/constants/api";
import {
  AdminDashboard,
  AdminLogs,
  type AdminLogServer,
  AdminReadableLogEntry,
  fetchAdminDashboard,
  fetchAdminLogs,
  requestChampionAnalysis,
  requestDatasetCollection,
  requestGameDataSync,
  requestRankingUpdate,
  toggleRankingScheduler,
} from "@/services/adminApi";

const ACTIVE_JOB_STATUSES = new Set(["PUBLISHED", "RUNNING"]);
const ACTIVE_JOB_POLL_INTERVAL_MS = 2000;

const formatBytes = (value: number) => {
  if (value < 0) return "제한 없음";
  if (value < 1024) return `${value} B`;
  const units = ["KB", "MB", "GB", "TB"];
  let size = value / 1024;
  let unitIndex = 0;

  while (size >= 1024 && unitIndex < units.length - 1) {
    size /= 1024;
    unitIndex += 1;
  }

  return `${size.toFixed(size >= 10 ? 1 : 2)} ${units[unitIndex]}`;
};

const formatDuration = (milliseconds: number) => {
  const totalSeconds = Math.floor(milliseconds / 1000);
  const days = Math.floor(totalSeconds / 86400);
  const hours = Math.floor((totalSeconds % 86400) / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);

  if (days > 0) return `${days}일 ${hours}시간`;
  if (hours > 0) return `${hours}시간 ${minutes}분`;
  if (minutes > 0) return `${minutes}분`;
  return `${totalSeconds}초`;
};

const formatInterval = (minutes: number) => {
  if (minutes >= 60 && minutes % 60 === 0) {
    return `${minutes / 60}시간`;
  }
  return `${minutes}분`;
};

const formatPercent = (value?: number) => {
  if (value === undefined || value < 0) return "측정 대기";
  return `${(value * 100).toFixed(1)}%`;
};

const formatDateTime = (value: string | null) => {
  if (!value) return "기록 없음";
  return new Intl.DateTimeFormat("ko-KR", {
    month: "long",
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  }).format(new Date(value));
};

const readableLogLevelClass = (level?: string) => {
  switch (level) {
    case "ERROR":
      return "bg-loss-soft text-loss ring-loss-line";
    case "WARN":
      return "bg-[#fff1dc] text-[#d66b12] ring-[#ffd8a8]";
    default:
      return "bg-[#e9f8f1] text-[#25825c] ring-[#c8ecd9]";
  }
};

const readableLogSourceLabel = (source?: string) => {
  if (source === "worker") return "Worker";
  if (source === "gateway") return "Gateway";
  return "API";
};

const formatActivityMeta = (activity: AdminReadableLogEntry) => {
  const parts = [
    activity.status !== null ? `status ${activity.status}` : null,
    activity.elapsedMs !== null ? `${activity.elapsedMs}ms` : null,
    activity.user ? `user ${activity.user}` : null,
    activity.traceId ? `trace ${activity.traceId}` : null,
  ].filter(Boolean);

  return parts.length ? parts.join(" · ") : "추가 메타데이터 없음";
};

const clampPercent = (value?: number | null) => {
  if (typeof value !== "number" || Number.isNaN(value)) {
    return 0;
  }
  return Math.min(100, Math.max(0, value));
};

const formatJobStatus = (status?: string | null) => {
  switch (status) {
    case "PUBLISHED":
      return "요청 전송됨";
    case "RUNNING":
      return "진행 중";
    case "COMPLETED":
      return "완료";
    case "FAILED":
      return "실패";
    case "PUBLISH_FAILED":
      return "전송 실패";
    default:
      return status ?? "상태 없음";
  }
};

const datasetRankingOptions = [
  { label: "전체", value: "ranking:all", detail: "챌린저/그마/마스터 통합" },
  { label: "챌린저", value: "ranking:challenger", detail: "최대 약 300명" },
  { label: "그마", value: "ranking:grandmaster", detail: "그랜드마스터" },
  { label: "마스터", value: "ranking:master", detail: "마스터" },
];

const rankerLimitOptions = [300, 500, 1000, 5000, 10000];
const matchCountOptions = [10, 15, 20, 30];

type LiveLogTail = {
  fileName: string;
  lines: string[];
  activities: AdminReadableLogEntry[];
};

const logServers = [
  { id: "API", label: "API 서버" },
  { id: "WORKER", label: "Worker 서버" },
  { id: "GATEWAY", label: "Riot Match Gateway" },
] as const;

export default function AdminPage() {
  const router = useRouter();
  const { user } = useAuth();
  const [dashboard, setDashboard] = useState<AdminDashboard | null>(null);
  const [logServer, setLogServer] = useState<AdminLogServer>("API");
  const [logs, setLogs] = useState<AdminLogs | null>(null);
  const [logError, setLogError] = useState("");
  const [logSocketStatus, setLogSocketStatus] = useState("연결 중");
  const [logRotated, setLogRotated] = useState(false);
  const [logPaused, setLogPaused] = useState(false);
  const logPausedRef = useRef(false);
  const pendingLogTail = useRef<LiveLogTail | null>(null);
  const logScroll = useRef<HTMLDivElement>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [isToggling, setIsToggling] = useState(false);
  const [isRequestingRankingUpdate, setIsRequestingRankingUpdate] = useState(false);
  const [isRequestingDatasetCollection, setIsRequestingDatasetCollection] = useState(false);
  const [isRequestingChampionAnalysis, setIsRequestingChampionAnalysis] = useState(false);
  const [isRequestingGameDataSync, setIsRequestingGameDataSync] = useState(false);
  const [isRefreshingLogs, setIsRefreshingLogs] = useState(false);
  const [errorMessage, setErrorMessage] = useState("");
  const [rankingUpdateMessage, setRankingUpdateMessage] = useState("");
  const [datasetCollectionMessage, setDatasetCollectionMessage] = useState("");
  const [championAnalysisMessage, setChampionAnalysisMessage] = useState("");
  const [gameDataSyncMessage, setGameDataSyncMessage] = useState("");
  const [datasetRankingKey, setDatasetRankingKey] = useState("ranking:all");
  const [datasetRankerLimit, setDatasetRankerLimit] = useState(500);
  const [datasetMatchCount, setDatasetMatchCount] = useState(15);
  const readableActivities = logs?.activities ?? [];

  const isClearlyNotAdmin = user?.role === "USER";

  const heapUsageRate = useMemo(() => {
    const memory = dashboard?.serverStatus.memory;
    if (!memory || memory.heapMaxBytes <= 0) return null;
    return (memory.heapUsedBytes / memory.heapMaxBytes) * 100;
  }, [dashboard]);

  const datasetProgressRate = useMemo(() => {
    const job = dashboard?.datasetCollection.latestJob;
    if (!job) return 0;
    if (job.uniqueMatchIds > 0) {
      return Math.min(100, (job.processedMatches / job.uniqueMatchIds) * 100);
    }
    if (job.totalPuuids > 0) {
      return Math.min(100, (job.processedPuuids / job.totalPuuids) * 100);
    }
    return 0;
  }, [dashboard]);

  const loadDashboard = async () => {
    setIsLoading(true);
    setErrorMessage("");

    try {
      const data = await fetchAdminDashboard();
      setDashboard(data);
    } catch (error) {
      const message = error instanceof Error ? error.message : "관리자 정보를 불러오지 못했습니다.";
      setErrorMessage(message);
      if (message.includes("만료") || message.includes("로그인")) {
        router.replace("/");
      }
    } finally {
      setIsLoading(false);
    }
  };

  useEffect(() => {
    if (isClearlyNotAdmin) {
      setIsLoading(false);
      setErrorMessage("관리자 권한이 필요합니다.");
      return;
    }

    void loadDashboard();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isClearlyNotAdmin]);

  const canLoadLogs = dashboard !== null && !isClearlyNotAdmin;
  useEffect(() => {
    if (!canLoadLogs) return;

    const controller = new AbortController();
    setIsRefreshingLogs(true);
    setLogError("");
    void fetchAdminLogs(logServer, null, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) setLogs(data);
      })
      .catch((error: unknown) => {
        if (!controller.signal.aborted) {
          setLogError(error instanceof Error ? error.message : "로그를 불러오지 못했습니다.");
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setIsRefreshingLogs(false);
      });

    return () => controller.abort();
  }, [canLoadLogs, logServer]);

  const selectedLogFile = logs?.files.find((file) => file.fileName === logs.selectedFileName);
  const liveLogFileName = selectedLogFile?.active ? selectedLogFile.fileName : null;

  const applyLogTail = (tail: LiveLogTail) => {
    setLogs((current) => current?.selectedFileName === tail.fileName
      ? { ...current, lines: tail.lines, activities: tail.activities }
      : current);
  };

  const changeLogPaused = (paused: boolean) => {
    logPausedRef.current = paused;
    setLogPaused(paused);
    if (!paused && pendingLogTail.current) {
      applyLogTail(pendingLogTail.current);
      pendingLogTail.current = null;
    }
  };

  useEffect(() => {
    if (!canLoadLogs || !liveLogFileName) return;

    const token = getAuthToken();
    if (!token) return;

    let active = true;
    pendingLogTail.current = null;
    logPausedRef.current = false;
    setLogPaused(false);
    setLogRotated(false);
    setLogSocketStatus("연결 중");

    const client = new Client({
      brokerURL: getStompSocketUrl(),
      connectHeaders: { Authorization: `Bearer ${token}` },
      reconnectDelay: 5000,
      onConnect: () => {
        if (!active) return;

        setLogSocketStatus("실시간 수신 중");
        client.subscribe(`/sub/admin/logs/${logServer}`, (message) => {
          if (!active) return;
          let tail: LiveLogTail;
          try {
            tail = JSON.parse(message.body) as LiveLogTail;
          } catch {
            return;
          }

          if (tail.fileName !== liveLogFileName) {
            setLogRotated(true);
            return;
          }
          if (logPausedRef.current) {
            pendingLogTail.current = tail;
          } else {
            applyLogTail(tail);
          }
        });
      },
      onWebSocketClose: () => {
        if (active) setLogSocketStatus("재연결 중");
      },
      onStompError: () => {
        if (!active) return;
        setLogSocketStatus("연결 실패");
        void client.deactivate();
      },
    });
    client.activate();
    return () => {
      active = false;
      void client.deactivate();
    };
  }, [canLoadLogs, liveLogFileName, logServer]);

  useLayoutEffect(() => {
    if (liveLogFileName && !logPaused && logScroll.current) {
      logScroll.current.scrollTop = logScroll.current.scrollHeight;
    }
  }, [liveLogFileName, logPaused, logs?.lines]);

  const hasActiveJob = [
    dashboard?.rankingScheduler.latestWorkerJob?.status,
    dashboard?.datasetCollection.latestJob?.status,
    dashboard?.championAnalysis.latestJob?.status,
    dashboard?.gameDataSync.latestJob?.status,
  ].some((status) => status != null && ACTIVE_JOB_STATUSES.has(status));

  useEffect(() => {
    if (!hasActiveJob || !canLoadLogs) return;

    const controller = new AbortController();
    let timer: number;
    const refresh = async () => {
      try {
        const data = await fetchAdminDashboard(controller.signal);
        if (!controller.signal.aborted) setDashboard(data);
      } catch {
        // Retry the status request on the next tick.
      } finally {
        if (!controller.signal.aborted) {
          timer = window.setTimeout(refresh, ACTIVE_JOB_POLL_INTERVAL_MS);
        }
      }
    };

    timer = window.setTimeout(refresh, ACTIVE_JOB_POLL_INTERVAL_MS);
    return () => {
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [hasActiveJob, canLoadLogs]);

  const handleToggleRankingScheduler = async () => {
    if (!dashboard || isToggling) return;

    const nextEnabled = !dashboard.rankingScheduler.enabled;
    setIsToggling(true);
    setErrorMessage("");
    setRankingUpdateMessage("");

    try {
      const nextStatus = await toggleRankingScheduler(nextEnabled);
      setDashboard((current) =>
        current ? { ...current, rankingScheduler: nextStatus } : current
      );
    } catch (error) {
      setErrorMessage(error instanceof Error ? error.message : "랭킹 스케줄러 설정을 바꾸지 못했습니다.");
    } finally {
      setIsToggling(false);
    }
  };

  const handleRequestRankingUpdate = async () => {
    if (isRequestingRankingUpdate) return;

    setIsRequestingRankingUpdate(true);
    setErrorMessage("");
    setRankingUpdateMessage("");

    try {
      const response = await requestRankingUpdate();
      setRankingUpdateMessage(`${response.message} jobId=${response.jobId}`);

      const nextDashboard = await fetchAdminDashboard();
      setDashboard(nextDashboard);
    } catch (error) {
      setErrorMessage(error instanceof Error ? error.message : "랭킹 업데이트 요청을 보내지 못했습니다.");
    } finally {
      setIsRequestingRankingUpdate(false);
    }
  };

  const handleRequestDatasetCollection = async () => {
    if (isRequestingDatasetCollection) return;

    const safeRankerLimit = Math.max(1, Math.min(10000, datasetRankerLimit));
    const safeMatchCount = Math.max(1, Math.min(100, datasetMatchCount));

    setIsRequestingDatasetCollection(true);
    setErrorMessage("");
    setDatasetCollectionMessage("");

    try {
      const response = await requestDatasetCollection({
        rankingKey: datasetRankingKey,
        rankerLimit: safeRankerLimit,
        matchCount: safeMatchCount,
        queueId: 420,
      });
      setDatasetRankerLimit(safeRankerLimit);
      setDatasetMatchCount(safeMatchCount);
      setDatasetCollectionMessage(
        `${response.message} 상위 ${safeRankerLimit.toLocaleString("ko-KR")}명 · 1인 ${safeMatchCount}게임 · jobId=${response.jobId}`,
      );

      const nextDashboard = await fetchAdminDashboard();
      setDashboard(nextDashboard);
    } catch (error) {
      setErrorMessage(error instanceof Error ? error.message : "데이터 수집 요청을 보내지 못했습니다.");
    } finally {
      setIsRequestingDatasetCollection(false);
    }
  };

  const handleRequestChampionAnalysis = async () => {
    if (isRequestingChampionAnalysis) return;

    setIsRequestingChampionAnalysis(true);
    setErrorMessage("");
    setChampionAnalysisMessage("");

    try {
      const response = await requestChampionAnalysis();
      setChampionAnalysisMessage(`${response.message} jobId=${response.jobId}`);

      const nextDashboard = await fetchAdminDashboard();
      setDashboard(nextDashboard);
    } catch (error) {
      setErrorMessage(error instanceof Error ? error.message : "챔피언 분석 요청을 보내지 못했습니다.");
    } finally {
      setIsRequestingChampionAnalysis(false);
    }
  };

  const handleRequestGameDataSync = async () => {
    if (isRequestingGameDataSync) return;

    setIsRequestingGameDataSync(true);
    setErrorMessage("");
    setGameDataSyncMessage("");

    try {
      const response = await requestGameDataSync();
      setGameDataSyncMessage(`${response.message} jobId=${response.jobId}`);

      const nextDashboard = await fetchAdminDashboard();
      setDashboard(nextDashboard);
    } catch (error) {
      setErrorMessage(error instanceof Error ? error.message : "게임 데이터 동기화 요청을 보내지 못했습니다.");
    } finally {
      setIsRequestingGameDataSync(false);
    }
  };

  const loadLogFile = async (fileName?: string | null) => {
    if (isRefreshingLogs) return;

    setIsRefreshingLogs(true);
    setLogError("");
    try {
      setLogs(await fetchAdminLogs(logServer, fileName));
    } catch (error) {
      setLogError(error instanceof Error ? error.message : "로그 파일을 불러오지 못했습니다.");
    } finally {
      setIsRefreshingLogs(false);
    }
  };

  if (isLoading && !dashboard) {
    return (
      <main className="min-h-[calc(100vh-4rem)] px-4 py-14 text-ink">
        <section className="mx-auto flex max-w-[34rem] flex-col items-center rounded-xl bg-white px-8 py-12 ring-1 ring-line">
          <Loader2 className="h-10 w-10 animate-spin text-primary" />
          <p className="mt-4 text-sm font-semibold text-muted">관리자 대시보드를 불러오는 중입니다.</p>
        </section>
      </main>
    );
  }

  if (!dashboard) {
    return (
      <main className="min-h-[calc(100vh-4rem)] px-4 py-14 text-ink">
        <section className="mx-auto max-w-[38rem] rounded-xl bg-white px-8 py-12 text-center ring-1 ring-line">
          <AlertCircle className="mx-auto h-12 w-12 text-primary" />
          <h1 className="mt-4 text-2xl font-bold">관리자 대시보드를 열 수 없습니다</h1>
          <p className="mt-3 text-sm font-medium text-muted">{errorMessage}</p>
          <Link
            href="/"
            className="mt-6 inline-flex h-12 items-center justify-center rounded-md bg-primary px-6 text-sm font-semibold text-white"
          >
            메인으로
          </Link>
        </section>
      </main>
    );
  }

  const { rankingScheduler, serverStatus } = dashboard;

  return (
    <main className="min-h-[calc(100vh-4rem)] px-4 py-10 text-ink lg:py-14">
      <section className="mx-auto max-w-[92rem]">
        <div className="rounded-xl bg-white p-6 ring-1 ring-line lg:p-8">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <div className="inline-flex items-center gap-2 rounded-md bg-tint px-3 py-1 text-xs font-semibold text-primary ring-1 ring-line">
                <ShieldCheck className="h-4 w-4" />
                Admin Dashboard
              </div>
              <h1 className="mt-4 text-3xl font-bold lg:text-5xl">관리자 대시보드</h1>
              <p className="mt-3 max-w-[44rem] break-keep text-sm font-medium leading-6 text-muted">
                랭킹 자동 갱신, 서버 상태 지표, 애플리케이션 로그를 한 곳에서 확인합니다.
              </p>
            </div>
            <button
              type="button"
              onClick={() => void loadDashboard()}
              className="inline-flex h-12 items-center gap-2 rounded-md border border-line bg-subtle px-5 text-sm font-semibold text-primary transition-colors hover:bg-tint-strong"
            >
              <RefreshCw className="h-4 w-4" />
              새로고침
            </button>
          </div>

          {errorMessage && (
            <div className="mt-5 rounded-lg bg-loss-soft px-4 py-3 text-sm font-semibold text-loss ring-1 ring-loss-line">
              {errorMessage}
            </div>
          )}

          <div className="mt-8 grid gap-5 xl:grid-cols-[0.9fr_1.1fr]">
            <section className="rounded-xl bg-subtle p-5 ring-1 ring-line">
              <div className="flex items-start justify-between gap-4">
                <div>
                  <p className="text-sm font-semibold text-muted">랭킹 자동 갱신</p>
                  <h2 className="mt-1 text-2xl font-bold">
                    {rankingScheduler.enabled
                      ? `${formatInterval(rankingScheduler.intervalMinutes)}마다 실행 중`
                      : "자동 실행 꺼짐"}
                  </h2>
                  <p className="mt-2 text-sm font-medium text-muted">
                    상태: {rankingScheduler.running ? "업데이트 진행 중" : rankingScheduler.lastResult}
                  </p>
                </div>
                <div className="flex flex-wrap justify-end gap-2">
                  <button
                    type="button"
                    onClick={() => void handleRequestRankingUpdate()}
                    disabled={isRequestingRankingUpdate}
                    className="inline-flex h-14 items-center gap-2 rounded-md bg-primary px-4 text-sm font-semibold text-white transition-transform disabled:opacity-60"
                  >
                    {isRequestingRankingUpdate ? (
                      <Loader2 className="h-5 w-5 animate-spin" />
                    ) : (
                      <RefreshCw className="h-5 w-5" />
                    )}
                    지금 업데이트
                  </button>
                  <button
                    type="button"
                    onClick={handleToggleRankingScheduler}
                    disabled={isToggling}
                    className="inline-flex h-14 items-center gap-2 rounded-md bg-white px-4 text-sm font-semibold text-primary ring-1 ring-line disabled:opacity-60"
                  >
                    {isToggling ? (
                      <Loader2 className="h-5 w-5 animate-spin" />
                    ) : rankingScheduler.enabled ? (
                      <ToggleRight className="h-7 w-7" />
                    ) : (
                      <ToggleLeft className="h-7 w-7" />
                    )}
                    {rankingScheduler.enabled ? "활성화" : "비활성화"}
                  </button>
                </div>
              </div>
              <div className="mt-5 grid gap-3 sm:grid-cols-2">
                <MetricCard
                  label="실행 주기"
                  value={formatInterval(rankingScheduler.intervalMinutes)}
                  icon={<RefreshCw className="h-5 w-5" />}
                />
                <MetricCard
                  label="마지막 트리거"
                  value={rankingScheduler.lastTrigger}
                  icon={<Activity className="h-5 w-5" />}
                />
                <MetricCard
                  label="마지막 시작"
                  value={formatDateTime(rankingScheduler.lastStartedAt)}
                  icon={<BarChart3 className="h-5 w-5" />}
                />
                <MetricCard
                  label="마지막 완료"
                  value={formatDateTime(rankingScheduler.lastFinishedAt)}
                  icon={<Gauge className="h-5 w-5" />}
                />
              </div>
              {rankingScheduler.lastErrorMessage && (
                <p className="mt-4 rounded-lg bg-loss-soft px-4 py-3 text-sm font-medium text-loss ring-1 ring-loss-line">
                  {rankingScheduler.lastErrorMessage}
                </p>
              )}
              {rankingUpdateMessage && (
                <p className="mt-4 rounded-lg bg-white px-4 py-3 text-sm font-medium text-primary ring-1 ring-line">
                  {rankingUpdateMessage}
                </p>
              )}
              {rankingScheduler.latestWorkerJob && (
                <div className="mt-4 rounded-lg bg-white px-4 py-3 text-sm font-medium text-muted ring-1 ring-line">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <p className="font-bold text-ink">최근 worker 작업</p>
                    <span className="rounded-md bg-tint px-3 py-1 text-xs font-semibold text-primary">
                      {formatJobStatus(rankingScheduler.latestWorkerJob.status)}
                    </span>
                  </div>
                  <p className="mt-2 break-keep">{rankingScheduler.latestWorkerJob.message ?? "메시지 없음"}</p>
                  <p className="mt-1 break-all text-xs text-faint">
                    jobId={rankingScheduler.latestWorkerJob.jobId}
                  </p>
                  <p className="mt-1 text-xs text-faint">
                    요청 {formatDateTime(rankingScheduler.latestWorkerJob.requestedAt)} · 완료{" "}
                    {formatDateTime(rankingScheduler.latestWorkerJob.completedAt)}
                  </p>
                </div>
              )}
            </section>

            <section className="rounded-xl bg-subtle p-5 ring-1 ring-line">
              <div className="flex items-center justify-between gap-3">
                <div>
                  <p className="text-sm font-semibold text-muted">서버 상태</p>
                  <h2 className="mt-1 text-2xl font-bold">Actuator / Micrometer 지표</h2>
                </div>
                <Server className="h-8 w-8 text-primary" />
              </div>
              <div className="mt-5 grid gap-3 md:grid-cols-2 xl:grid-cols-3">
                <MetricCard
                  label="Uptime"
                  value={formatDuration(serverStatus.uptimeMs)}
                  icon={<Activity className="h-5 w-5" />}
                />
                <MetricCard
                  label="Heap 사용량"
                  value={heapUsageRate === null ? "측정 대기" : `${heapUsageRate.toFixed(1)}%`}
                  detail={`${formatBytes(serverStatus.memory.heapUsedBytes)} / ${formatBytes(serverStatus.memory.heapMaxBytes)}`}
                  icon={<Server className="h-5 w-5" />}
                />
                <MetricCard
                  label="Process CPU"
                  value={formatPercent(serverStatus.cpu.processCpuLoad)}
                  icon={<Cpu className="h-5 w-5" />}
                />
                <MetricCard
                  label="Live Threads"
                  value={`${serverStatus.threads.live}`}
                  detail={`peak ${serverStatus.threads.peak}`}
                  icon={<Gauge className="h-5 w-5" />}
                />
                <MetricCard
                  label="HTTP 요청 수"
                  value={`${serverStatus.http.requestCount}`}
                  detail={`평균 ${serverStatus.http.averageMs.toFixed(1)}ms`}
                  icon={<BarChart3 className="h-5 w-5" />}
                />
                <MetricCard
                  label="최대 응답 시간"
                  value={`${serverStatus.http.maxMs.toFixed(1)}ms`}
                  icon={<Activity className="h-5 w-5" />}
                />
              </div>
              <div className="mt-5 flex flex-wrap gap-2">
                {Object.entries(serverStatus.monitoring).map(([key, path]) => (
                  <a
                    key={key}
                    href={getApiUrl(path)}
                    target="_blank"
                    rel="noreferrer"
                    className="inline-flex h-10 items-center rounded-md bg-white px-4 text-xs font-semibold text-primary ring-1 ring-line transition-colors hover:bg-tint-strong"
                  >
                    {key.replace("Url", "")}
                  </a>
                ))}
              </div>
            </section>
          </div>

          <Link href="/admin/tune" className="my-4 inline-flex rounded border border-line bg-white px-4 py-2 font-semibold text-primary">
            AI 학습 데이터 채점
          </Link>

          <ServiceReadinessPanel />
          <DatabaseInventoryPanel />

          <section className="mt-5 rounded-xl bg-subtle p-5 ring-1 ring-line">
            <div className="flex flex-wrap items-start justify-between gap-4">
              <div>
                <div className="inline-flex items-center gap-2 rounded-md bg-white px-3 py-1 text-xs font-semibold text-primary ring-1 ring-line">
                  <Database className="h-4 w-4" />
                  Dataset Collection
                </div>
                <h2 className="mt-3 text-2xl font-bold">상위 랭커 게임 학습 데이터 수집</h2>
                <p className="mt-2 max-w-[54rem] break-keep text-sm font-medium leading-6 text-muted">
                  Redis 랭킹 상위 PUUID를 기준으로 원하는 인원과 게임 수만큼 최근 솔로랭크 매치를 수집하고, MySQL과 MongoDB에 중복 없이 저장합니다.
                </p>
              </div>
              <button
                type="button"
                onClick={() => void handleRequestDatasetCollection()}
                disabled={isRequestingDatasetCollection}
                className="inline-flex h-14 items-center gap-2 rounded-md bg-primary px-5 text-sm font-semibold text-white transition-transform disabled:opacity-60"
              >
                {isRequestingDatasetCollection ? (
                  <Loader2 className="h-5 w-5 animate-spin" />
                ) : (
                  <Database className="h-5 w-5" />
                )}
                데이터 수집 시작
              </button>
            </div>

            <div className="mt-5 grid gap-3 xl:grid-cols-[1.15fr_0.85fr]">
              <div className="rounded-xl bg-white p-4 ring-1 ring-line">
                <p className="text-xs font-semibold text-muted">랭킹 범위</p>
                <div className="mt-3 grid gap-2 sm:grid-cols-2 xl:grid-cols-4">
                  {datasetRankingOptions.map((option) => {
                    const selected = datasetRankingKey === option.value;
                    return (
                      <button
                        key={option.value}
                        type="button"
                        onClick={() => setDatasetRankingKey(option.value)}
                        className={`rounded-lg px-4 py-3 text-left transition-colors ring-1 ${
                          selected
                            ? "bg-primary text-white ring-primary"
                            : "bg-subtle text-ink ring-line hover:bg-tint-strong"
                        }`}
                      >
                        <span className="block text-sm font-semibold">{option.label}</span>
                        <span className={`mt-1 block text-xs font-medium ${selected ? "text-white/85" : "text-muted"}`}>
                          {option.detail}
                        </span>
                      </button>
                    );
                  })}
                </div>
              </div>

              <div className="rounded-xl bg-white p-4 ring-1 ring-line">
                <div className="grid gap-4 sm:grid-cols-2">
                  <div>
                    <p className="text-xs font-semibold text-muted">수집 랭커 수</p>
                    <div className="mt-3 flex flex-wrap gap-2">
                      {rankerLimitOptions.map((limit) => (
                        <button
                          key={limit}
                          type="button"
                          onClick={() => setDatasetRankerLimit(limit)}
                          className={`h-9 rounded-md px-3 text-xs font-semibold transition-colors ring-1 ${
                            datasetRankerLimit === limit
                              ? "bg-primary text-white ring-primary"
                              : "bg-subtle text-primary ring-line hover:bg-tint-strong"
                          }`}
                        >
                          {limit.toLocaleString("ko-KR")}명
                        </button>
                      ))}
                    </div>
                    <input
                      type="number"
                      min={1}
                      max={10000}
                      value={datasetRankerLimit}
                      onChange={(event) => setDatasetRankerLimit(Number(event.target.value))}
                      className="mt-3 h-11 w-full rounded-md border border-line bg-subtle px-4 text-sm font-semibold text-ink outline-none focus:border-primary"
                    />
                  </div>

                  <div>
                    <p className="text-xs font-semibold text-muted">1인당 게임 수</p>
                    <div className="mt-3 flex flex-wrap gap-2">
                      {matchCountOptions.map((count) => (
                        <button
                          key={count}
                          type="button"
                          onClick={() => setDatasetMatchCount(count)}
                          className={`h-9 rounded-md px-3 text-xs font-semibold transition-colors ring-1 ${
                            datasetMatchCount === count
                              ? "bg-primary text-white ring-primary"
                              : "bg-subtle text-primary ring-line hover:bg-tint-strong"
                          }`}
                        >
                          {count}게임
                        </button>
                      ))}
                    </div>
                    <input
                      type="number"
                      min={1}
                      max={100}
                      value={datasetMatchCount}
                      onChange={(event) => setDatasetMatchCount(Number(event.target.value))}
                      className="mt-3 h-11 w-full rounded-md border border-line bg-subtle px-4 text-sm font-semibold text-ink outline-none focus:border-primary"
                    />
                  </div>
                </div>
              </div>
            </div>

            {datasetCollectionMessage && (
              <p className="mt-4 rounded-lg bg-white px-4 py-3 text-sm font-medium text-primary ring-1 ring-line">
                {datasetCollectionMessage}
              </p>
            )}

            {dashboard.datasetCollection.latestJob ? (
              <div className="mt-5 rounded-xl bg-white p-5 ring-1 ring-line">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div>
                    <p className="text-xs font-semibold text-muted">
                      {dashboard.datasetCollection.latestJob.rankingKey ?? "ranking:challenger"}
                    </p>
                    <h3 className="mt-1 text-xl font-bold text-ink">
                      {formatJobStatus(dashboard.datasetCollection.latestJob.status)}
                    </h3>
                    <p className="mt-1 break-keep text-sm font-medium text-muted">
                      {dashboard.datasetCollection.latestJob.message ?? "진행 메시지 없음"}
                    </p>
                  </div>
                  <span className="rounded-md bg-tint px-4 py-2 text-xs font-semibold text-primary ring-1 ring-line">
                    {dashboard.datasetCollection.latestJob.phase}
                  </span>
                </div>

                <div className="mt-5 h-3 overflow-hidden rounded-full bg-tint-strong">
                  <div
                    className="h-full rounded-full bg-primary transition-all duration-500"
                    style={{ width: `${datasetProgressRate}%` }}
                  />
                </div>
                <p className="mt-2 text-right text-xs font-semibold text-muted">
                  {datasetProgressRate.toFixed(1)}%
                </p>

                <div className="mt-5 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
                  <MetricCard
                    label="PUUID 처리"
                    value={`${dashboard.datasetCollection.latestJob.processedPuuids} / ${dashboard.datasetCollection.latestJob.totalPuuids}`}
                    detail={`상위 ${dashboard.datasetCollection.latestJob.rankerLimit}명 요청`}
                    icon={<Database className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="Unique Match"
                    value={`${dashboard.datasetCollection.latestJob.uniqueMatchIds}`}
                    detail={`후보 ${dashboard.datasetCollection.latestJob.candidateMatchIds}개`}
                    icon={<BarChart3 className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="저장된 Mongo raw"
                    value={`${dashboard.datasetCollection.latestJob.savedMongoParticipants}`}
                    detail={`MySQL match ${dashboard.datasetCollection.latestJob.savedMysqlMatches}개`}
                    icon={<Database className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="실패 / 재시도"
                    value={`${dashboard.datasetCollection.latestJob.failedMatches} / ${dashboard.datasetCollection.latestJob.retryCount}`}
                    detail={`중복 스킵 ${dashboard.datasetCollection.latestJob.skippedDuplicateMatches}`}
                    icon={<AlertCircle className="h-5 w-5" />}
                  />
                </div>

                <p className="mt-4 break-all text-xs font-medium text-faint">
                  jobId={dashboard.datasetCollection.latestJob.jobId} · updatedAt{" "}
                  {formatDateTime(dashboard.datasetCollection.latestJob.updatedAt)}
                </p>
              </div>
            ) : (
              <div className="mt-5 rounded-xl bg-white px-5 py-8 text-center text-sm font-semibold text-muted ring-1 ring-line">
                아직 실행된 데이터 수집 작업이 없습니다.
              </div>
            )}
          </section>

          <section className="mt-5 rounded-xl bg-subtle p-5 ring-1 ring-line">
            <div className="flex flex-wrap items-start justify-between gap-4">
              <div>
                <div className="inline-flex items-center gap-2 rounded-md bg-white px-3 py-1 text-xs font-semibold text-primary ring-1 ring-line">
                  <RefreshCw className="h-4 w-4" />
                  Game Data Sync
                </div>
                <h2 className="mt-3 text-2xl font-bold">게임 데이터 동기화</h2>
                <p className="mt-2 max-w-[54rem] break-keep text-sm font-medium leading-6 text-muted">
                  Data Dragon 최신 버전을 기준으로 챔피언, 스킬, 아이템, 소환사 주문, 룬 메타데이터를 Worker에서 동기화합니다.
                </p>
              </div>
              <button
                type="button"
                onClick={() => void handleRequestGameDataSync()}
                disabled={isRequestingGameDataSync}
                className="inline-flex h-14 items-center gap-2 rounded-md bg-primary px-5 text-sm font-semibold text-white transition-transform disabled:opacity-60"
              >
                {isRequestingGameDataSync ? (
                  <Loader2 className="h-5 w-5 animate-spin" />
                ) : (
                  <RefreshCw className="h-5 w-5" />
                )}
                게임 데이터 동기화
              </button>
            </div>

            {gameDataSyncMessage && (
              <p className="mt-4 rounded-lg bg-white px-4 py-3 text-sm font-medium text-primary ring-1 ring-line">
                {gameDataSyncMessage}
              </p>
            )}

            {dashboard.gameDataSync.latestJob ? (
              <div className="mt-5 rounded-xl bg-white p-5 ring-1 ring-line">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div>
                    <p className="text-xs font-semibold text-muted">
                      Data Dragon {dashboard.gameDataSync.latestJob.version ?? "version 대기"}
                    </p>
                    <h3 className="mt-1 text-xl font-bold text-ink">
                      {formatJobStatus(dashboard.gameDataSync.latestJob.status)}
                    </h3>
                    <p className="mt-1 break-keep text-sm font-medium text-muted">
                      {dashboard.gameDataSync.latestJob.message ?? "진행 메시지 없음"}
                    </p>
                  </div>
                  <span className="rounded-md bg-tint px-4 py-2 text-xs font-semibold text-primary ring-1 ring-line">
                    {dashboard.gameDataSync.latestJob.version ?? "동기화 대기"}
                  </span>
                </div>

                <div className="mt-5 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
                  <MetricCard
                    label="챔피언"
                    value={`${dashboard.gameDataSync.latestJob.championCount}`}
                    detail="챔피언/스킬 메타"
                    icon={<Database className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="아이템"
                    value={`${dashboard.gameDataSync.latestJob.itemCount}`}
                    detail="Data Dragon item"
                    icon={<BarChart3 className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="소환사 주문"
                    value={`${dashboard.gameDataSync.latestJob.summonerSpellCount}`}
                    detail="spell metadata"
                    icon={<Gauge className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="룬"
                    value={`${dashboard.gameDataSync.latestJob.runeCount}`}
                    detail="runesReforged"
                    icon={<Activity className="h-5 w-5" />}
                  />
                </div>

                <p className="mt-4 break-all text-xs font-medium text-faint">
                  jobId={dashboard.gameDataSync.latestJob.jobId} · requestedAt{" "}
                  {formatDateTime(dashboard.gameDataSync.latestJob.requestedAt)}
                </p>
              </div>
            ) : (
              <div className="mt-5 rounded-xl bg-white px-5 py-8 text-center text-sm font-semibold text-muted ring-1 ring-line">
                아직 실행된 게임 데이터 동기화 작업이 없습니다.
              </div>
            )}
          </section>

          <section className="mt-5 rounded-xl bg-subtle p-5 ring-1 ring-line">
            <div className="flex flex-wrap items-start justify-between gap-4">
              <div>
                <div className="inline-flex items-center gap-2 rounded-md bg-white px-3 py-1 text-xs font-semibold text-primary ring-1 ring-line">
                  <BarChart3 className="h-4 w-4" />
                  Champion Analysis
                </div>
                <h2 className="mt-3 text-2xl font-bold">챔피언 분석 실행</h2>
                <p className="mt-2 max-w-[54rem] break-keep text-sm font-medium leading-6 text-muted">
                  MongoDB에 저장된 참가자 raw 데이터를 기준으로 챔피언별 픽, 승패, 아이템, 스펠, 상성 통계 스냅샷을 계산합니다.
                </p>
              </div>
              <button
                type="button"
                onClick={() => void handleRequestChampionAnalysis()}
                disabled={isRequestingChampionAnalysis}
                className="inline-flex h-14 items-center gap-2 rounded-md bg-primary px-5 text-sm font-semibold text-white transition-transform disabled:opacity-60"
              >
                {isRequestingChampionAnalysis ? (
                  <Loader2 className="h-5 w-5 animate-spin" />
                ) : (
                  <BarChart3 className="h-5 w-5" />
                )}
                챔피언 분석 시작
              </button>
            </div>

            {championAnalysisMessage && (
              <p className="mt-4 rounded-lg bg-white px-4 py-3 text-sm font-medium text-primary ring-1 ring-line">
                {championAnalysisMessage}
              </p>
            )}

            {["FAILED", "PUBLISH_FAILED"].includes(dashboard.championAnalysis.latestJob?.status ?? "") && (
              <p role="alert" className="mt-4 rounded-lg bg-red-50 px-4 py-3 text-sm font-semibold text-red-800">
                {dashboard.championAnalysis.latestJob?.message ?? "챔피언 분석에 실패했습니다."}
              </p>
            )}

            {dashboard.championAnalysis.latestJob ? (
              <div className="mt-5 rounded-xl bg-white p-5 ring-1 ring-line">
                <div className="flex flex-wrap items-center justify-between gap-3">
                  <div>
                    <p className="text-xs font-semibold text-muted">
                      {dashboard.championAnalysis.latestJob.sourceCollection ?? "riot_match_participant_raw"}
                    </p>
                    <h3 className="mt-1 text-xl font-bold text-ink">
                      {formatJobStatus(dashboard.championAnalysis.latestJob.status)}
                    </h3>
                    {!["FAILED", "PUBLISH_FAILED"].includes(dashboard.championAnalysis.latestJob.status ?? "") && (
                      <p className="mt-1 break-keep text-sm font-medium text-muted">
                        {dashboard.championAnalysis.latestJob.message ?? "진행 메시지 없음"}
                      </p>
                    )}
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className="rounded-md bg-tint px-4 py-2 text-xs font-semibold text-primary ring-1 ring-line">
                      {clampPercent(dashboard.championAnalysis.latestJob.progressPercent)}%
                    </span>
                    <span className="rounded-md bg-tint px-4 py-2 text-xs font-semibold text-primary ring-1 ring-line">
                      patch {dashboard.championAnalysis.latestJob.patchVersion ?? "대기"}
                    </span>
                  </div>
                </div>

                <div className="mt-4">
                  <div className="flex items-center justify-between text-xs font-semibold text-faint">
                    <span>{dashboard.championAnalysis.latestJob.phase ?? "REQUESTED"}</span>
                    <span>{clampPercent(dashboard.championAnalysis.latestJob.progressPercent)}%</span>
                  </div>
                  <div className="mt-2 h-3 overflow-hidden rounded-full bg-tint-strong">
                    <div
                      className="h-full rounded-full bg-primary transition-[width] duration-500"
                      style={{
                        width: `${clampPercent(dashboard.championAnalysis.latestJob.progressPercent)}%`,
                      }}
                    />
                  </div>
                </div>

                <div className="mt-5 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
                  <MetricCard
                    label="분석 참가자"
                    value={`${dashboard.championAnalysis.latestJob.totalParticipants}`}
                    detail="Mongo raw participant"
                    icon={<Database className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="분석 매치"
                    value={`${dashboard.championAnalysis.latestJob.totalMatches}`}
                    detail="중복 matchId 제거 기준"
                    icon={<BarChart3 className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="분석 챔피언"
                    value={`${dashboard.championAnalysis.latestJob.totalChampions}`}
                    detail="championId distinct"
                    icon={<Gauge className="h-5 w-5" />}
                  />
                  <MetricCard
                    label="Snapshot"
                    value={dashboard.championAnalysis.latestJob.snapshotId ? "생성됨" : "대기 중"}
                    detail={dashboard.championAnalysis.latestJob.snapshotId ?? "worker 처리 대기"}
                    icon={<Activity className="h-5 w-5" />}
                  />
                </div>

                <p className="mt-4 break-all text-xs font-medium text-faint">
                  jobId={dashboard.championAnalysis.latestJob.jobId} · requestedAt{" "}
                  {formatDateTime(dashboard.championAnalysis.latestJob.requestedAt)}
                </p>
              </div>
            ) : (
              <div className="mt-5 rounded-xl bg-white px-5 py-8 text-center text-sm font-semibold text-muted ring-1 ring-line">
                아직 실행된 챔피언 분석 작업이 없습니다.
              </div>
            )}
          </section>

          <section className="mt-5 rounded-xl bg-subtle p-5 ring-1 ring-line">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div>
                <p className="text-sm font-semibold text-muted">로그 모니터링</p>
                <h2 className="mt-1 text-2xl font-bold">시간별 애플리케이션 로그</h2>
                <p className="mt-2 break-all text-xs font-medium text-faint">{logs?.filePath}</p>
                <p className="mt-1 text-xs font-medium text-muted">현재 로그는 실시간으로 갱신되며, 이전 로그는 선택한 파일을 그대로 보여줍니다.</p>
              </div>
              <button
                type="button"
                onClick={() => void loadLogFile(logs?.selectedFileName)}
                disabled={isRefreshingLogs}
                className="inline-flex h-11 items-center gap-2 rounded-md bg-white px-4 text-sm font-semibold text-primary ring-1 ring-line disabled:opacity-60"
              >
                {isRefreshingLogs ? <Loader2 className="h-4 w-4 animate-spin" /> : <FileText className="h-4 w-4" />}
                로그 새로고침
              </button>
            </div>

            <div role="group" aria-label="로그 서버 선택" className="mt-4 flex flex-wrap gap-2">
              {logServers.map(({ id, label }) => (
                <button
                  key={id}
                  type="button"
                  aria-pressed={logServer === id}
                  disabled={isRefreshingLogs}
                  onClick={() => {
                    if (id !== logServer) {
                      setLogs(null);
                      setLogServer(id);
                    }
                  }}
                  className={`rounded-md px-4 py-2 text-sm font-semibold ring-1 ring-line disabled:cursor-wait ${
                    logServer === id ? "bg-primary text-white" : "bg-white text-primary hover:bg-tint"
                  }`}
                >
                  {label}
                </button>
              ))}
            </div>

            {liveLogFileName && (
              <div className="mt-3 flex flex-wrap items-center gap-2 text-sm text-muted">
                <span role="status">{logRotated ? "새 로그 파일로 기록 중" : logPaused ? "실시간 표시 일시정지" : logSocketStatus}</span>
                {logRotated ? (
                  <button type="button" className="font-semibold text-primary" onClick={() => void loadLogFile()}>
                    현재 로그 열기
                  </button>
                ) : (
                  <button type="button" className="font-semibold text-primary" onClick={() => changeLogPaused(!logPaused)}>
                    {logPaused ? "최신 로그 따라가기" : "일시정지"}
                  </button>
                )}
              </div>
            )}

            {logError && <p role="alert" className="mt-3 text-sm font-semibold text-red-800">{logError}</p>}

            <div className="mt-5 rounded-xl bg-white p-3 ring-1 ring-line">
              <div className="mb-3 flex items-center justify-between gap-3 px-1">
                <p className="text-xs font-semibold text-muted">로그 파일 선택</p>
                <p className="text-xs font-medium text-faint">
                  최근 {logs?.files.length ?? 0}개 파일
                </p>
              </div>
              {logs?.files.length ? (
                <div className="flex gap-2 overflow-x-auto pb-1">
                  {logs.files.map((file) => {
                    const isSelected = file.fileName === logs.selectedFileName;

                    return (
                      <button
                        key={file.filePath}
                        type="button"
                        onClick={() => {
                          if (!isSelected) void loadLogFile(file.fileName);
                        }}
                        aria-pressed={isSelected}
                        disabled={isRefreshingLogs}
                        className={`flex min-w-[11rem] flex-col items-start rounded-lg px-4 py-3 text-left transition-all disabled:opacity-60 ${
                          isSelected
                            ? "bg-primary text-white"
                            : "bg-subtle text-ink ring-1 ring-line hover:bg-tint-strong"
                          }`}
                      >
                        <span className="text-sm font-semibold">{file.displayName}</span>
                        <span
                          className={`mt-1 text-xs font-medium ${
                            isSelected ? "text-white/78" : "text-muted"
                          }`}
                        >
                          {file.active ? "실시간 작성 중" : file.compressed ? "압축 로그" : "로그 파일"} · {formatBytes(file.sizeBytes)}
                        </span>
                      </button>
                    );
                  })}
                </div>
              ) : (
                <div className="rounded-lg bg-subtle px-4 py-5 text-center text-sm font-medium text-muted">
                  {isRefreshingLogs ? "로그를 불러오는 중입니다." : "이 서버에 생성된 로그 파일이 없습니다."}
                </div>
              )}
            </div>

            <div className="mt-5 rounded-xl bg-white p-4 ring-1 ring-line">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <p className="text-xs font-semibold text-muted">읽기 쉬운 활동 로그</p>
                  <h3 className="mt-1 text-lg font-bold text-ink">사람이 읽는 운영 이벤트</h3>
                </div>
                <span className="rounded-md bg-subtle px-3 py-1 text-xs font-semibold text-primary ring-1 ring-line">
                  최근 {readableActivities.length}건
                </span>
              </div>

              <div className="mt-4 max-h-[20rem] space-y-2 overflow-auto pr-1">
                {readableActivities.length ? (
                  readableActivities
                    .slice(-40)
                    .reverse()
                    .map((activity, index) => (
                      <div
                        key={`${activity.traceId ?? activity.occurredAt ?? index}-${index}`}
                        className="rounded-lg bg-subtle px-4 py-3 ring-1 ring-line"
                      >
                        <div className="flex flex-wrap items-center gap-2 text-[0.7rem] font-semibold">
                          <span className={`rounded-md px-2 py-0.5 ring-1 ${readableLogLevelClass(activity.level)}`}>
                            {activity.level}
                          </span>
                          <span className="rounded-md bg-white px-2 py-0.5 text-primary ring-1 ring-line">
                            {readableLogSourceLabel(activity.source)}
                          </span>
                          <span className="rounded-md bg-white px-2 py-0.5 text-muted ring-1 ring-line">
                            {activity.category}
                          </span>
                          <span className="text-faint">{activity.occurredAt ?? "시간 정보 없음"}</span>
                        </div>
                        <p className="mt-2 break-keep text-sm font-semibold text-ink">{activity.message}</p>
                        {activity.detail ? (
                          <p className="mt-1 break-all text-xs font-medium text-muted">{activity.detail}</p>
                        ) : null}
                        <p className="mt-1 break-all text-[0.7rem] font-medium text-faint">
                          {formatActivityMeta(activity)}
                        </p>
                      </div>
                    ))
                ) : (
                  <div className="rounded-lg bg-subtle px-4 py-6 text-center text-sm font-medium text-muted">
                    선택한 파일에 표시할 운영 이벤트가 없습니다.
                  </div>
                )}
              </div>
            </div>

            <div className="mt-5 flex items-center justify-between gap-3 px-1">
              <p className="text-xs font-semibold text-muted">원본 로그</p>
              <p className="text-xs font-medium text-faint">문제 추적용 상세 로그</p>
            </div>
            <div
              key={logs?.selectedFileName}
              ref={logScroll}
              onScroll={(event) => {
                const box = event.currentTarget;
                if (liveLogFileName && !logPausedRef.current && box.scrollHeight - box.clientHeight - box.scrollTop > 24) {
                  changeLogPaused(true);
                }
              }}
              className="mt-5 max-h-[28rem] overflow-auto rounded-xl bg-ink p-4 text-xs font-medium leading-6 text-tint-strong"
            >
              {logs?.lines.length ? (
                logs.lines.map((line, index) => (
                  <pre key={`${index}-${line}`} className="whitespace-pre-wrap break-words">
                    {line}
                  </pre>
                ))
              ) : (
                <p className="text-primary-line">{logs?.message ?? "표시할 로그가 없습니다."}</p>
              )}
            </div>
          </section>
        </div>
      </section>
    </main>
  );
}

function MetricCard({
  label,
  value,
  detail,
  icon,
}: {
  label: string;
  value: string;
  detail?: string;
  icon: ReactNode;
}) {
  return (
    <div className="rounded-xl bg-white p-4 ring-1 ring-line">
      <div className="flex items-center justify-between gap-3 text-primary">
        <p className="text-xs font-semibold text-muted">{label}</p>
        {icon}
      </div>
      <p className="mt-3 text-xl font-bold text-ink">{value}</p>
      {detail && <p className="mt-1 text-xs font-medium text-muted">{detail}</p>}
    </div>
  );
}
