import { type CSSProperties, useMemo } from "react";
import Image from "next/image";
import { buildMatchSummary, type MatchSummary } from "../_lib/matchSummary";
import { getChampionIconUrl } from "../_lib/summonerImageUrls";
import type { Match } from "../_types/summonerTypes";
import { matchFilters, type MatchFilterKey } from "./MatchListControls";

const RECENT_CHAMPION_GAME_LIMIT = 10;

const buildWinLossPieStyle = (wins: number, losses: number): CSSProperties => {
  const games = wins + losses;

  if (games === 0) {
    return { background: "var(--color-tint)" };
  }

  const winPercent = (wins / games) * 100;

  return {
    background: `conic-gradient(var(--color-win) 0% ${winPercent}%, var(--color-loss) ${winPercent}% 100%)`,
  };
};

function RecentChampion({
  champion,
}: {
  champion: MatchSummary["champions"][number];
}) {
  return (
    <div className="flex min-w-0 items-center gap-2.5">
      <Image
        src={getChampionIconUrl(champion.championNameEn)}
        width={40}
        height={40}
        alt=""
        className="h-10 w-10 shrink-0 rounded-md"
      />
      <div className="min-w-0 text-[13px] leading-[1.15rem]">
        <div className="truncate text-[15px] font-semibold text-ink">
          {champion.championNameKo}
        </div>
        <div className="truncate tabular-nums text-muted">
          {champion.games}게임 · {Math.round(champion.winRate)}%
        </div>
        <div className="tabular-nums text-muted">
          KDA {champion.kda.toFixed(2)}
        </div>
      </div>
    </div>
  );
}

export function MatchSummarySection({
  activeMatchFilter,
  filteredMatches,
  matchSummary,
}: {
  activeMatchFilter: MatchFilterKey;
  filteredMatches: Match[];
  matchSummary: MatchSummary;
}) {
  const recentChampionSummary = useMemo(
    () =>
      buildMatchSummary(filteredMatches.slice(0, RECENT_CHAMPION_GAME_LIMIT)),
    [filteredMatches]
  );
  const hiddenRecentChampions = recentChampionSummary.champions.slice(3);

  return (
    <section
      aria-label="게임 요약"
      className="flex flex-wrap items-center gap-x-8 gap-y-4 rounded-xl border border-line bg-white px-5 py-4"
    >
      <div className="flex items-center gap-4">
        <div
          className="h-[88px] w-[88px] shrink-0 rounded-full p-[9px]"
          style={buildWinLossPieStyle(matchSummary.wins, matchSummary.losses)}
        >
          <div className="flex h-full w-full items-center justify-center rounded-full bg-white text-lg font-bold tabular-nums">
            {Math.round(matchSummary.winRate)}%
          </div>
        </div>
        <div>
          <div className="text-[13px] text-muted">
            {matchFilters.find((filter) => filter.key === activeMatchFilter)
              ?.label || "전체"}{" "}
            {matchSummary.games}게임
          </div>
          <div className="mt-1 text-2xl font-bold">
            <span className="text-win">{matchSummary.wins}승</span>{" "}
            <span className="text-loss">{matchSummary.losses}패</span>
          </div>
        </div>
      </div>

      <dl className="flex gap-8">
        <div>
          <dt className="text-[13px] text-muted">평균 KDA</dt>
          <dd className="mt-1 text-2xl font-bold tabular-nums">
            {matchSummary.kda.toFixed(2)}
          </dd>
          <dd className="mt-0.5 text-[13px] tabular-nums text-muted">
            {[matchSummary.kills, matchSummary.deaths, matchSummary.assists]
              .map((total) =>
                (total / Math.max(1, matchSummary.games)).toFixed(1)
              )
              .join(" / ")}
          </dd>
        </div>
        <div>
          <dt className="text-[13px] text-muted">
            평균 <b className="font-bold text-ink">ARCANE SCORE</b>
          </dt>
          <dd className="mt-1 text-2xl font-bold tabular-nums">
            {matchSummary.averageAiScore?.toFixed(1) ?? "미계산"}
          </dd>
        </div>
      </dl>

      <div className="min-w-[17rem] flex-1 border-line lg:border-l lg:pl-6">
        <div className="flex items-center justify-between text-[13px] text-muted">
          <span>최근 {recentChampionSummary.games}게임 챔피언</span>
          {hiddenRecentChampions.length > 0 && (
            <div className="group relative">
              <button
                type="button"
                aria-label={`나머지 챔피언 ${hiddenRecentChampions.length}개`}
                className="rounded bg-tint px-2 py-0.5 font-semibold text-muted hover:bg-tint-strong"
              >
                +{hiddenRecentChampions.length}
              </button>
              <div className="pointer-events-none absolute right-0 top-full z-30 mt-2 flex max-h-64 w-[17rem] flex-col gap-2 overflow-y-auto rounded-lg border border-line bg-white p-3 opacity-0 shadow-pop transition-opacity group-focus-within:pointer-events-auto group-focus-within:opacity-100 group-hover:pointer-events-auto group-hover:opacity-100">
                {hiddenRecentChampions.map((champion) => (
                  <RecentChampion
                    key={champion.championId}
                    champion={champion}
                  />
                ))}
              </div>
            </div>
          )}
        </div>
        {recentChampionSummary.topChampions.length > 0 ? (
          <div className="mt-2 grid grid-cols-3 gap-x-4 gap-y-2 max-sm:[&>div]:flex-col max-sm:[&>div]:items-start max-sm:[&>div]:gap-1">
            {recentChampionSummary.topChampions.map((champion) => (
              <RecentChampion key={champion.championId} champion={champion} />
            ))}
          </div>
        ) : (
          <p className="mt-2 text-sm text-muted">
            최근 10게임의 챔피언 기록이 없습니다.
          </p>
        )}
      </div>
    </section>
  );
}
