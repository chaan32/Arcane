"use client";

import { useEffect, useMemo, useState } from "react";
import Image from "next/image";
import { Check, Copy, RefreshCw, Star } from "lucide-react";
import {
  isFavoriteSummoner,
  saveRecentSummoner,
  toStoredSummoner,
  toggleFavoriteSummoner,
} from "@/lib/summonerSearchStorage";
import { getDataDragonProfileIconUrl } from "@/services/dataDragonApi";
import type { SummonerData } from "../_hooks/useSummonerData";
import type { MatchSummary } from "../_lib/matchSummary";
import { extractTierName, normalizeTierName } from "../_lib/summonerFormatters";
import type { Profile, Summoner } from "../_types/summonerTypes";
import { FallbackImage } from "./FallbackImage";

type RankDetail = Summoner["soloRank"];

const getProfileIconUrl = (profile: Profile | null): string => {
  if (profile?.profileIconId) {
    return getDataDragonProfileIconUrl(profile.profileIconId);
  }

  return profile?.profileUrl || "";
};

const getTierIconUrl = (rankTier?: string): string => {
  const tierName = extractTierName(rankTier || "").toLowerCase();

  return tierName
    ? `https://raw.communitydragon.org/latest/plugins/rcp-fe-lol-shared-components/global/default/${tierName}.png`
    : "";
};

const getLegacyTierIconUrl = (rankTier?: string): string => {
  const tierName = extractTierName(rankTier || "").toLowerCase();

  return tierName
    ? `https://raw.communitydragon.org/latest/plugins/rcp-fe-lol-static-assets/global/default/images/ranked-emblem/emblem-${tierName}.png`
    : "";
};

const hasRankInfo = (rank?: RankDetail | null): boolean =>
  Boolean(rank?.rankTier && normalizeTierName(rank.rankTier) !== "UNRANKED");

const getRankWinRate = (rank?: RankDetail | null): number => {
  const wins = rank?.rankWin ?? 0;
  const losses = rank?.rankDefeat ?? 0;
  const games = wins + losses;

  return games > 0 ? (wins / games) * 100 : 0;
};

function RankSummary({ label, rank }: { label: string; rank?: RankDetail }) {
  if (!rank || !hasRankInfo(rank)) {
    return (
      <div className="flex min-w-0 items-center gap-2 sm:gap-3">
        <Image
          src="/sad_mumu_final.png"
          alt=""
          width={72}
          height={72}
          className="h-12 w-12 shrink-0 object-contain sm:h-[72px] sm:w-[72px]"
        />
        <div>
          <div className="text-[13px] text-muted">{label}</div>
          <div className="mt-0.5 font-bold">언랭크</div>
        </div>
      </div>
    );
  }

  return (
    <div className="flex min-w-0 items-center gap-2 sm:gap-3">
      <FallbackImage
        sources={[
          getTierIconUrl(rank.rankTier),
          getLegacyTierIconUrl(rank.rankTier),
          "/sad-summoner.svg",
        ]}
        alt=""
        width={80}
        height={80}
        className="h-12 w-12 shrink-0 object-contain sm:h-20 sm:w-20"
        placeholderClassName="shrink-0 rounded-lg bg-tint"
      />
      <div className="min-w-0">
        <div className="text-[13px] text-muted">{label}</div>
        <div className="truncate font-bold leading-tight sm:text-xl">
          {rank.rankTier}
        </div>
        <div className="text-[15px] font-semibold tabular-nums text-primary">
          {rank.rankLP.toLocaleString()} LP
        </div>
        <div className="mt-0.5 text-[13px] tabular-nums text-muted">
          {rank.rankWin}승 {rank.rankDefeat}패 ·{" "}
          {getRankWinRate(rank).toFixed(1)}%
        </div>
      </div>
    </div>
  );
}

export function SummonerProfileHeader({
  matchSummary,
  summoner,
}: {
  matchSummary: MatchSummary;
  summoner: SummonerData;
}) {
  const {
    data,
    profile,
    isInitialLoading,
    isRefreshing,
    isMatchRefreshWaiting,
    isLoadingMoreMatches,
    refreshStatus,
    handleRefresh,
  } = summoner;
  const [isFavorite, setIsFavorite] = useState(false);
  const [copiedSummoner, setCopiedSummoner] = useState(false);
  const currentStoredSummoner = useMemo(
    () =>
      data
        ? toStoredSummoner({
            id: data.id,
            puuid: data.puuid,
            gameName: data.gameName,
            tagLine: data.tagLine,
            profileUrl: getProfileIconUrl(profile),
            level: profile?.summonerLevel ?? 0,
          })
        : null,
    [data, profile]
  );

  const positionMaxCount = Math.max(
    ...matchSummary.positionDistribution.map((position) => position.count),
    1
  );

  useEffect(() => {
    if (!currentStoredSummoner) return;

    saveRecentSummoner(currentStoredSummoner);
    setIsFavorite(isFavoriteSummoner(currentStoredSummoner));
  }, [currentStoredSummoner]);

  const handleToggleFavorite = () => {
    if (!currentStoredSummoner) return;

    toggleFavoriteSummoner(currentStoredSummoner);
    setIsFavorite(isFavoriteSummoner(currentStoredSummoner));
  };

  const handleCopySummoner = async () => {
    if (!data) return;

    const summonerName = `${data.gameName}#${data.tagLine}`;

    try {
      await navigator.clipboard.writeText(summonerName);
      setCopiedSummoner(true);
      window.setTimeout(() => setCopiedSummoner(false), 1400);
    } catch (error) {
      console.error("소환사 이름 복사 실패:", error);
    }
  };

  return (
    <div className="grid divide-y divide-line rounded-xl border border-line bg-white xl:grid-cols-[minmax(0,1fr)_minmax(0,1.25fr)_minmax(0,0.9fr)] xl:divide-x xl:divide-y-0">
      <section className="flex min-w-0 items-center gap-4 p-4">
        <div className="relative shrink-0">
          <FallbackImage
            sources={[getProfileIconUrl(profile), profile?.profileUrl]}
            alt="프로필 아이콘"
            width={84}
            height={84}
            className="h-[84px] w-[84px] rounded-lg bg-tint object-cover"
            placeholderClassName="rounded-lg bg-tint"
          />
          <span className="absolute -bottom-1.5 left-1/2 -translate-x-1/2 rounded bg-ink px-2 text-[13px] font-semibold leading-5 text-white">
            {profile?.summonerLevel}
          </span>
        </div>
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <h1 className="text-2xl font-bold leading-tight [overflow-wrap:anywhere]">
              {data?.gameName}
              <span className="ml-1.5 font-medium text-muted">
                #{data?.tagLine}
              </span>
            </h1>
            <button
              type="button"
              onClick={handleCopySummoner}
              className="inline-flex h-7 w-7 items-center justify-center rounded-md text-muted transition-colors hover:bg-tint hover:text-primary"
              aria-label="소환사 이름 복사"
              title="소환사 이름 복사"
            >
              {copiedSummoner ? (
                <Check className="h-4 w-4" />
              ) : (
                <Copy className="h-4 w-4" />
              )}
            </button>
            <button
              type="button"
              onClick={handleToggleFavorite}
              className={`inline-flex h-7 w-7 items-center justify-center rounded-md transition-colors hover:bg-tint ${
                isFavorite ? "text-primary" : "text-muted"
              }`}
              aria-label="즐겨찾기"
              aria-pressed={isFavorite}
              title="즐겨찾기"
            >
              <Star
                className="h-4 w-4"
                fill={isFavorite ? "currentColor" : "none"}
              />
            </button>
          </div>
          <div className="mt-2.5 flex flex-wrap items-center gap-x-3 gap-y-2">
            <button
              type="button"
              onClick={handleRefresh}
              disabled={
                !data ||
                isInitialLoading ||
                !refreshStatus.canRefresh ||
                isRefreshing ||
                isLoadingMoreMatches
              }
              className="inline-flex h-9 items-center gap-2 rounded-md bg-primary px-4 text-sm font-semibold text-white transition-colors hover:bg-primary-strong disabled:cursor-not-allowed disabled:bg-primary-line"
            >
              <RefreshCw
                className={`h-4 w-4 ${isRefreshing ? "animate-spin" : ""}`}
                aria-hidden="true"
              />
              {isMatchRefreshWaiting
                ? "재시도 대기 중"
                : isRefreshing
                  ? "갱신 중"
                  : "전적 갱신"}
            </button>
            <span className="text-[13px] leading-[1.15rem] text-muted">
              {refreshStatus.lastUpdatedLabel}
              <br />
              <span className="font-semibold text-primary">
                {isMatchRefreshWaiting
                  ? "Riot 호출 한도가 돌아오면 갱신을 이어갑니다"
                  : isRefreshing
                    ? "갱신 중"
                    : refreshStatus.availabilityLabel}
              </span>
            </span>
          </div>
        </div>
      </section>

      <section
        aria-label="랭크 티어"
        className="grid min-w-0 grid-cols-2 items-center gap-2 p-4 sm:gap-4"
      >
        <RankSummary label="솔로랭크" rank={data?.soloRank} />
        <RankSummary label="자유랭크" rank={data?.flexRank} />
      </section>

      <section className="flex min-w-0 flex-col justify-between gap-2 p-4">
        <div className="flex items-baseline justify-between gap-3">
          <h2 className="text-base font-bold">포지션 분포</h2>
          <span className="text-[13px] text-muted">
            {matchSummary.positionGames}게임
          </span>
        </div>
        <div className="grid grid-cols-5 gap-2">
          {matchSummary.positionDistribution.map((position) => {
            const isTopPosition =
              position.count > 0 && position.count === positionMaxCount;

            return (
              <div
                key={position.label}
                className="flex min-w-0 flex-col items-center"
                title={`${position.label} ${position.count}게임`}
              >
                <div className="flex h-11 w-full items-end justify-center border-b border-line">
                  <div
                    className={`w-6 rounded-t-sm ${
                      isTopPosition ? "bg-primary" : "bg-primary-line"
                    }`}
                    style={{
                      height: `${(position.count / positionMaxCount) * 100}%`,
                    }}
                  />
                </div>
                <Image
                  src={position.icon}
                  alt={position.label}
                  width={20}
                  height={20}
                  className={`mt-1.5 h-5 w-5 ${
                    position.count > 0 ? "" : "opacity-35"
                  }`}
                />
                <span
                  className={`mt-0.5 text-xs tabular-nums ${
                    isTopPosition ? "font-bold text-primary" : "text-muted"
                  }`}
                >
                  {Math.round(position.percent)}%
                </span>
              </div>
            );
          })}
        </div>
      </section>
    </div>
  );
}
