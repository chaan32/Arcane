"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { apiJson, ApiRequestError } from "@/services/apiClient";
import { runeApi, toRuneMap } from "@/services/runeApi";
import { spellApi } from "@/services/spellApi";
import type { Spell } from "@/types/spell";
import {
  getElapsedLabel,
  getRemainingRefreshLabel,
} from "../_lib/summonerFormatters";
import type {
  Mastery,
  Match,
  Profile,
  Summoner,
} from "../_types/summonerTypes";

const REFRESH_COOLDOWN_MS = 15 * 60 * 1000;

type QueuedMatchRefresh = { jobId: string; matches: Match[] };
type MatchRefreshResult = {
  status: "QUEUED" | "RUNNING" | "WAITING" | "COMPLETED" | "FAILED";
  matches: Match[];
  refreshedAt: string | null;
};

async function waitForMatchRefresh(
  jobId: string,
  isCurrent: () => boolean,
  onWaiting: (waiting: boolean) => void
) {
  for (let attempt = 0; attempt < 90 && isCurrent(); attempt += 1) {
    const job = await apiJson<MatchRefreshResult>(
      `/api/v1/summoner/matches/refresh/${jobId}`,
      { cache: "no-store" }
    );
    if (!isCurrent()) return null;
    onWaiting(job.status === "WAITING");
    if (job.status === "COMPLETED") return job;
    if (job.status === "FAILED")
      throw new Error("전적 갱신에 실패했어요. 잠시 후 다시 시도해 주세요.");
    await new Promise<void>((resolve) => window.setTimeout(resolve, 2000));
  }
  if (isCurrent())
    throw new Error(
      "전적 갱신이 계속 진행 중이에요. 잠시 후 다시 확인해 주세요."
    );
  return null;
}

const parseApiDateTime = (value?: string | null): number | null => {
  if (!value) return null;

  const normalizedValue = value.replace(/(\.\d{3})\d+/, "$1");
  const timestamp = new Date(normalizedValue).getTime();

  return Number.isNaN(timestamp) ? null : timestamp;
};

const RATE_LIMIT_MESSAGE =
  "서버가 Riot API 요청 제한에 걸렸습니다. 잠시 후 다시 시도해 주세요.";

const getRateLimitErrorMessage = (error: unknown): string | null => {
  // 503은 Riot 장애로, 소환사가 없는 것(404)과 다르게 다시 시도하라고 안내한다
  if (
    error instanceof ApiRequestError &&
    (error.status === 429 || error.status === 503)
  ) {
    return error.message && !error.message.startsWith("HTTP error!")
      ? error.message
      : RATE_LIMIT_MESSAGE;
  }

  return null;
};

type LoadingState = {
  tier: boolean;
  matches: boolean;
  profile: boolean;
};

const createInitialLoadingState = (): LoadingState => ({
  tier: true,
  matches: true,
  profile: true,
});

const mergeUniqueMatches = (
  currentMatches: Match[],
  nextMatches: Match[]
): Match[] => {
  const matchIds = new Set(
    currentMatches.map((match) => match.metaData.matchId)
  );
  const uniqueNextMatches = nextMatches.filter(
    (match) => !matchIds.has(match.metaData.matchId)
  );

  return [...currentMatches, ...uniqueNextMatches];
};

const getParticipantFromMatch = (match: Match, index: number) =>
  match.participants[`player${index}` as keyof Match["participants"]];

const collectSpellIdsFromMatches = (matches: Match[]) => {
  const ids: number[] = [];

  matches.forEach((match) => {
    if (match.myData.summoner1Id) ids.push(match.myData.summoner1Id);
    if (match.myData.summoner2Id) ids.push(match.myData.summoner2Id);

    for (let i = 0; i < 10; i++) {
      const player = getParticipantFromMatch(match, i);
      if (player?.summoner1Id) ids.push(player.summoner1Id);
      if (player?.summoner2Id) ids.push(player.summoner2Id);
    }
  });

  return ids;
};

export function useSummonerData(gameName: string, tagLine: string) {
  const [data, setData] = useState<Summoner | null>(null);
  const [matchData, setMatchData] = useState<Match[]>([]);
  const [profile, setProfile] = useState<Profile | null>(null);
  const [masteryData, setMasteryData] = useState<Mastery[]>([]);
  const [spell, setSpell] = useState<Record<number, Spell> | null>(null);
  const { data: runeTree } = useQuery({
    queryKey: ["runeTree"],
    queryFn: runeApi.getRuneTree,
    staleTime: 1000 * 60 * 60,
  });
  const rune = useMemo(
    () => (runeTree ? toRuneMap(runeTree) : null),
    [runeTree]
  );
  const requestedSpellIdsRef = useRef(new Set<number>());
  const [notFoundMessage, setNotFoundMessage] = useState<string | null>(null);
  const [rateLimitMessage, setRateLimitMessage] = useState<string | null>(null);
  const [loadingState, setLoadingState] = useState<LoadingState>(
    createInitialLoadingState
  );
  const [now, setNow] = useState(() => Date.now());
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [isMatchRefreshWaiting, setIsMatchRefreshWaiting] = useState(false);
  const [matchRefreshMessage, setMatchRefreshMessage] = useState<string | null>(
    null
  );
  const [matchPage, setMatchPage] = useState(1);
  const [hasMoreMatches, setHasMoreMatches] = useState(true);
  const [isLoadingMoreMatches, setIsLoadingMoreMatches] = useState(false);
  const [loadMoreError, setLoadMoreError] = useState<string | null>(null);
  const [expandedMatches, setExpandedMatches] = useState<
    Record<string, boolean>
  >({});
  const requestVersionRef = useRef(0);
  const summonerQuery = useMemo(
    () => new URLSearchParams({ gameName, tagLine }).toString(),
    [gameName, tagLine]
  );
  const summonerQueryWithRefresh = useCallback(
    (refresh: boolean) => `${summonerQuery}&refresh=${refresh}`,
    [summonerQuery]
  );
  const isInitialLoading =
    !notFoundMessage &&
    !rateLimitMessage &&
    (loadingState.tier || loadingState.matches || loadingState.profile);

  const refreshStatus = useMemo(() => {
    const updatedAt = parseApiDateTime(data?.matchRefreshedAt);

    if (!updatedAt) {
      return {
        canRefresh: true,
        lastUpdatedLabel: "갱신 기록 없음",
        availabilityLabel: "갱신 가능",
      };
    }

    const elapsedMs = Math.max(0, now - updatedAt);
    const remainingMs = REFRESH_COOLDOWN_MS - elapsedMs;
    const canRefresh = remainingMs <= 0;

    return {
      canRefresh,
      lastUpdatedLabel: `최근 갱신 ${getElapsedLabel(updatedAt, now)}`,
      availabilityLabel: canRefresh
        ? "갱신 가능"
        : getRemainingRefreshLabel(remainingMs),
    };
  }, [data?.matchRefreshedAt, now]);

  const toggleMatchExpand = useCallback((matchId: string) => {
    setExpandedMatches((prev) => ({
      ...prev,
      [matchId]: !prev[matchId],
    }));
  }, []);

  useEffect(() => {
    requestVersionRef.current += 1;
    setNotFoundMessage(null);
    setRateLimitMessage(null);
    setData(null);
    setMatchData([]);
    setProfile(null);
    setMasteryData([]);
    setLoadingState(createInitialLoadingState());
    setIsRefreshing(false);
    setIsMatchRefreshWaiting(false);
    setMatchRefreshMessage(null);
    setMatchPage(1);
    setHasMoreMatches(true);
    setIsLoadingMoreMatches(false);
    setLoadMoreError(null);
    setExpandedMatches({});
    return () => {
      requestVersionRef.current += 1;
    };
  }, [gameName, tagLine]);

  useEffect(() => {
    const intervalId = window.setInterval(() => {
      setNow(Date.now());
    }, 60 * 1000);

    return () => window.clearInterval(intervalId);
  }, []);

  useEffect(() => {
    let isCancelled = false;
    const requestVersion = requestVersionRef.current;

    const fetchSummonerData = async () => {
      try {
        const result = await apiJson<Summoner>(
          `/api/v1/summoner/tier?${summonerQueryWithRefresh(false)}`,
          { method: "GET" }
        );

        if (isCancelled || requestVersion !== requestVersionRef.current) return;
        setData(result);
      } catch (error) {
        if (isCancelled || requestVersion !== requestVersionRef.current) return;

        const nextRateLimitMessage = getRateLimitErrorMessage(error);
        if (nextRateLimitMessage) {
          setNotFoundMessage(null);
          setRateLimitMessage(nextRateLimitMessage);
          return;
        }

        if (error instanceof ApiRequestError && error.status === 404) {
          setNotFoundMessage(error.message);
          return;
        }

        console.error("❌ API 요청 실패:", error);
        setData(null);
      } finally {
        if (!isCancelled && requestVersion === requestVersionRef.current) {
          setLoadingState((current) => ({ ...current, tier: false }));
        }
      }
    };

    fetchSummonerData();

    return () => {
      isCancelled = true;
    };
  }, [summonerQueryWithRefresh]);

  useEffect(() => {
    let isCancelled = false;
    const requestVersion = requestVersionRef.current;

    const isCurrent = () =>
      !isCancelled && requestVersion === requestVersionRef.current;
    const fetchMatchData = async () => {
      try {
        const stored = await apiJson<Match[]>(
          `/api/v1/summoner/matches/stored?${summonerQuery}`,
          { cache: "no-store" }
        );
        if (!isCurrent()) return;

        setMatchData(stored);
        setMatchPage(1);
        setHasMoreMatches(stored.length >= 20);
        setLoadingState((current) => ({ ...current, matches: false }));
        if (stored.length > 0) return;

        setIsRefreshing(true);
        const queued = await apiJson<QueuedMatchRefresh>(
          `/api/v1/summoner/matches/refresh?${summonerQuery}`,
          { method: "POST" }
        );
        if (!isCurrent()) return;
        setMatchData(queued.matches);
        const job = await waitForMatchRefresh(
          queued.jobId,
          isCurrent,
          setIsMatchRefreshWaiting
        );
        if (!job) return;
        setMatchData(job.matches);
        setHasMoreMatches(job.matches.length >= 20);
        if (job.refreshedAt) {
          setData((current) =>
            current ? { ...current, matchRefreshedAt: job.refreshedAt } : current
          );
        }
        setNow(Date.now());
      } catch (error) {
        if (!isCurrent()) return;
        setMatchRefreshMessage(
          error instanceof Error ? error.message : "전적을 불러오지 못했어요."
        );
      } finally {
        if (isCurrent()) {
          setLoadingState((current) => ({ ...current, matches: false }));
          setIsRefreshing(false);
          setIsMatchRefreshWaiting(false);
        }
      }
    };

    fetchMatchData();

    return () => {
      isCancelled = true;
    };
  }, [summonerQuery]);

  useEffect(() => {
    let isCancelled = false;
    const requestVersion = requestVersionRef.current;

    const fetchProfileData = async () => {
      try {
        const result = await apiJson<Profile>(
          `/api/v1/summoner/profile?${summonerQueryWithRefresh(false)}`
        );

        if (isCancelled || requestVersion !== requestVersionRef.current) return;
        setProfile(result);
      } catch (error) {
        if (isCancelled || requestVersion !== requestVersionRef.current) return;

        const nextRateLimitMessage = getRateLimitErrorMessage(error);
        if (nextRateLimitMessage) {
          setNotFoundMessage(null);
          setRateLimitMessage(nextRateLimitMessage);
          return;
        }

        if (error instanceof ApiRequestError && error.status === 404) {
          setNotFoundMessage(error.message);
          return;
        }

        console.error("❌ 프로필 API 요청 실패:", error);
        setProfile(null);
      } finally {
        if (!isCancelled && requestVersion === requestVersionRef.current) {
          setLoadingState((current) => ({ ...current, profile: false }));
        }
      }
    };

    fetchProfileData();

    return () => {
      isCancelled = true;
    };
  }, [summonerQueryWithRefresh]);

  useEffect(() => {
    let isCancelled = false;

    const fetchMasteryData = async () => {
      try {
        const result = await apiJson<Mastery[]>(
          `/api/v1/summoner/mastery?${summonerQuery}`
        );

        if (isCancelled) return;
        setMasteryData(result);
      } catch (error) {
        if (isCancelled) return;

        const nextRateLimitMessage = getRateLimitErrorMessage(error);
        if (nextRateLimitMessage) {
          setNotFoundMessage(null);
          setRateLimitMessage(nextRateLimitMessage);
          return;
        }

        console.error("❌ 숙련도 API 요청 실패:", error);
        setMasteryData([]);
      }
    };

    fetchMasteryData();

    return () => {
      isCancelled = true;
    };
  }, [summonerQuery]);

  const handleRefresh = async () => {
    if (
      !data ||
      isInitialLoading ||
      !refreshStatus.canRefresh ||
      isRefreshing ||
      isLoadingMoreMatches
    ) {
      return;
    }

    const requestVersion = requestVersionRef.current;
    const isCurrent = () => requestVersion === requestVersionRef.current;
    setIsRefreshing(true);
    setMatchRefreshMessage(null);
    setRateLimitMessage(null);

    try {
      const queued = await apiJson<QueuedMatchRefresh>(
        `/api/v1/summoner/matches/refresh?${summonerQuery}`,
        { method: "POST" }
      );
      if (!isCurrent()) return;
      if (queued.matches.length > 0) {
        setMatchData((current) => mergeUniqueMatches(current, queued.matches));
      }

      const job = await waitForMatchRefresh(
        queued.jobId,
        isCurrent,
        setIsMatchRefreshWaiting
      );
      if (!job) return;
      setMatchData(job.matches);
      setMatchPage(1);
      setHasMoreMatches(job.matches.length >= 20);
      setExpandedMatches({});
      if (job.refreshedAt) {
        setData((current) =>
          current ? { ...current, matchRefreshedAt: job.refreshedAt } : current
        );
      }
      setNow(Date.now());
    } catch (error) {
      if (isCurrent()) {
        setMatchRefreshMessage(
          error instanceof Error ? error.message : "전적 갱신에 실패했어요."
        );
      }
    } finally {
      if (isCurrent()) {
        setIsRefreshing(false);
        setIsMatchRefreshWaiting(false);
      }
    }
  };

  const loadMoreMatches = useCallback(async () => {
    if (isLoadingMoreMatches || isRefreshing || !hasMoreMatches) {
      return;
    }

    const nextPage = matchPage + 1;
    const requestVersion = requestVersionRef.current;
    setIsLoadingMoreMatches(true);
    setLoadMoreError(null);

    try {
      const result = await apiJson<Match[]>(
        `/api/v1/summoner/matches/${nextPage}?${summonerQueryWithRefresh(
          false
        )}`
      );
      const nextMatches = Array.isArray(result) ? result : [];

      if (requestVersion !== requestVersionRef.current) return;

      setMatchData((currentMatches) =>
        mergeUniqueMatches(currentMatches, nextMatches)
      );
      setMatchPage(nextPage);
      setHasMoreMatches(nextMatches.length >= 20);
    } catch (error) {
      if (requestVersion !== requestVersionRef.current) return;

      setLoadMoreError(
        getRateLimitErrorMessage(error) ??
          "전적을 더 불러오지 못했어요. 다시 시도해 주세요."
      );
    } finally {
      if (requestVersion === requestVersionRef.current) {
        setIsLoadingMoreMatches(false);
      }
    }
  }, [
    hasMoreMatches,
    isLoadingMoreMatches,
    isRefreshing,
    matchPage,
    summonerQueryWithRefresh,
  ]);

  // 주문마다 한 번만 요청한다. 실패한 ID를 다시 요청하면 무한 반복된다
  useEffect(() => {
    const requestedIds = requestedSpellIdsRef.current;
    const newSpellIds = collectSpellIdsFromMatches(matchData).filter(
      (id) => !requestedIds.has(id)
    );
    if (newSpellIds.length === 0) return;

    newSpellIds.forEach((id) => requestedIds.add(id));
    void spellApi.fetchSpellsByIds(newSpellIds).then((spellData) => {
      setSpell((currentSpell) => ({ ...currentSpell, ...spellData }));
    });
  }, [matchData]);

  return {
    data,
    matchData,
    profile,
    masteryData,
    spell,
    rune,
    notFoundMessage,
    rateLimitMessage,
    matchRefreshMessage,
    isMatchesLoading: loadingState.matches,
    isInitialLoading,
    isRefreshing,
    isMatchRefreshWaiting,
    isLoadingMoreMatches,
    hasMoreMatches,
    loadMoreError,
    refreshStatus,
    expandedMatches,
    toggleMatchExpand,
    handleRefresh,
    loadMoreMatches,
  };
}

export type SummonerData = ReturnType<typeof useSummonerData>;
