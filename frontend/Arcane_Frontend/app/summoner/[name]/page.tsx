"use client";

import React, { useCallback, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { getSummonerUrl, parseSummonerSlug } from "@/utils/navigation";
import { MatchCard } from "./_components/MatchCard";
import {
  MatchFilterTabs,
  MatchLoadMoreButton,
  matchFilters,
  type MatchFilterKey,
} from "./_components/MatchListControls";
import { MatchSummarySection } from "./_components/MatchSummarySection";
import { SummonerProfileHeader } from "./_components/SummonerProfileHeader";
import { SummonerSidebar } from "./_components/SummonerSidebar";
import {
  SummonerLoadingView,
  SummonerNotFoundView,
  SummonerRateLimitView,
} from "./_components/SummonerStatusViews";
import { useSummonerData } from "./_hooks/useSummonerData";
import {
  buildMatchSummary,
  getMatchFilterKey,
  getQueueName,
} from "./_lib/matchSummary";
import { getMatchDateKey, getMatchDateLabel } from "./_lib/summonerFormatters";

export default function SummonerPage({
  params,
}: {
  params: Promise<{ name: string }>;
}) {
  const resolvedParams = React.use(params);
  const router = useRouter();
  const [gameName, tagLine] = parseSummonerSlug(resolvedParams.name);

  const summoner = useSummonerData(gameName, tagLine);
  const {
    data,
    matchData,
    masteryData,
    spell,
    rune,
    notFoundMessage,
    rateLimitMessage,
    matchRefreshMessage,
    isMatchesLoading,
    isInitialLoading,
    isRefreshing,
    isLoadingMoreMatches,
    hasMoreMatches,
    loadMoreError,
    expandedMatches,
    toggleMatchExpand,
    loadMoreMatches,
  } = summoner;
  const [activeMatchFilter, setActiveMatchFilter] =
    useState<MatchFilterKey>("all");

  const filterCounts = useMemo(() => {
    const counts = matchFilters.reduce(
      (acc, filter) => ({ ...acc, [filter.key]: 0 }),
      {} as Record<MatchFilterKey, number>
    );

    matchData.forEach((match) => {
      counts.all += 1;
      counts[getMatchFilterKey(match.metaData.queueId)] += 1;
    });

    return counts;
  }, [matchData]);

  const filteredMatches = useMemo(() => {
    if (activeMatchFilter === "all") return matchData;

    return matchData.filter(
      (match) => getMatchFilterKey(match.metaData.queueId) === activeMatchFilter
    );
  }, [activeMatchFilter, matchData]);

  const matchSummary = useMemo(
    () => buildMatchSummary(filteredMatches),
    [filteredMatches]
  );
  const matchDateStats = useMemo(() => {
    const stats = new Map<
      string,
      {
        wins: number;
        losses: number;
      }
    >();

    filteredMatches.forEach((match) => {
      const key = getMatchDateKey(match.metaData.gameEndTimestamp);
      const current = stats.get(key) || { wins: 0, losses: 0 };

      if (match.myData.win) {
        current.wins += 1;
      } else {
        current.losses += 1;
      }

      stats.set(key, current);
    });

    return stats;
  }, [filteredMatches]);

  const handleSummonerClick = useCallback(
    (nextGameName: string, nextTagLine: string) => {
      router.push(getSummonerUrl(`${nextGameName}#${nextTagLine}`));
    },
    [router]
  );

  if (rateLimitMessage && matchData.length === 0 && !isMatchesLoading) {
    return (
      <SummonerRateLimitView
        message={rateLimitMessage}
        onRetry={() => router.push("/")}
      />
    );
  }

  if (notFoundMessage && matchData.length === 0 && !isMatchesLoading) {
    return (
      <SummonerNotFoundView
        message={notFoundMessage}
        onRetry={() => router.push("/")}
      />
    );
  }

  if (isInitialLoading && matchData.length === 0) {
    return <SummonerLoadingView />;
  }

  const matchNotice = matchRefreshMessage ?? rateLimitMessage;

  return (
    <div
      data-summoner-page
      className="flex min-h-screen justify-center bg-canvas text-ink"
    >
      <div className="flex w-full max-w-[92rem] flex-col px-4 pb-8 pt-4 lg:pb-10 lg:pt-5">
        {matchNotice && (
          <p
            role="status"
            className="mb-3 rounded-md border border-line bg-white px-4 py-2 text-sm"
          >
            {matchNotice}
          </p>
        )}
        <SummonerProfileHeader
          matchSummary={matchSummary}
          summoner={summoner}
        />
        <div className="mt-3 flex flex-col gap-3 md:flex-row">
          <SummonerSidebar
            masteryData={masteryData}
            matchSummary={matchSummary}
          />
          <div className="flex min-w-0 flex-1 flex-col gap-3 md:ml-0 xl:max-w-[82.5rem]">
            <MatchFilterTabs
              activeFilter={activeMatchFilter}
              counts={filterCounts}
              onChange={setActiveMatchFilter}
            />
            <MatchSummarySection
              activeMatchFilter={activeMatchFilter}
              filteredMatches={filteredMatches}
              matchSummary={matchSummary}
            />
            <div className="flex flex-col gap-2">
              {filteredMatches.map((match, index) => {
                const isExpanded = Boolean(
                  expandedMatches[match.metaData.matchId]
                );
                const previousMatch = filteredMatches[index - 1];
                const matchDateKey = getMatchDateKey(
                  match.metaData.gameEndTimestamp
                );
                const dateStats = matchDateStats.get(matchDateKey);
                const shouldShowDateSeparator =
                  !previousMatch ||
                  getMatchDateKey(previousMatch.metaData.gameEndTimestamp) !==
                    matchDateKey;

                return (
                  <React.Fragment key={match.metaData.matchId}>
                    {shouldShowDateSeparator && (
                      <div className="flex items-center gap-3 px-2 py-1">
                        <div className="h-px flex-1 bg-line" />
                        <div className="group relative">
                          <div
                            tabIndex={0}
                            className="cursor-default rounded-md bg-white px-4 py-1.5 text-[13px] font-semibold text-muted ring-1 ring-line outline-none transition-colors focus-visible:bg-tint focus-visible:ring-2 focus-visible:ring-primary/35"
                          >
                            {getMatchDateLabel(match.metaData.gameEndTimestamp)}
                          </div>
                          <div className="pointer-events-none absolute left-1/2 top-full z-20 mt-2 -translate-x-1/2 whitespace-nowrap rounded-lg bg-ink px-4 py-2 text-[13px] font-semibold text-white opacity-0 shadow-pop transition-opacity group-hover:opacity-100 group-focus-within:opacity-100">
                            {dateStats
                              ? `${dateStats.wins}승 ${dateStats.losses}패`
                              : "전적 없음"}
                          </div>
                        </div>
                        <div className="h-px flex-1 bg-line" />
                      </div>
                    )}
                    <MatchCard
                      isExpanded={isExpanded}
                      match={match}
                      queueName={getQueueName(match.metaData.queueId)}
                      rune={rune}
                      spell={spell}
                      onSummonerClick={handleSummonerClick}
                      onToggleExpand={toggleMatchExpand}
                    />
                  </React.Fragment>
                );
              })}
              <MatchLoadMoreButton
                errorMessage={loadMoreError}
                hasMoreMatches={hasMoreMatches}
                isDisabled={
                  !data?.puuid || isLoadingMoreMatches || isRefreshing
                }
                isLoading={isLoadingMoreMatches || isRefreshing}
                onLoadMore={loadMoreMatches}
              />
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
