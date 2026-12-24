import { useMemo } from "react";
import Image from "next/image";
import type { MatchSummary } from "../_lib/matchSummary";
import { getChampionIconUrl } from "../_lib/summonerImageUrls";
import type { Mastery } from "../_types/summonerTypes";
import { FallbackImage } from "./FallbackImage";

const getChampionMasteryIconUrl = (championId?: number): string =>
  championId
    ? `https://raw.communitydragon.org/latest/plugins/rcp-be-lol-game-data/global/default/v1/champion-icons/${championId}.png`
    : "/sad-summoner.svg";

const formatPercent = (value: number): string => `${value.toFixed(1)}%`;

export function SummonerSidebar({
  masteryData,
  matchSummary,
}: {
  masteryData: Mastery[];
  matchSummary: MatchSummary;
}) {
  const topMasteries = useMemo(
    () =>
      [...masteryData]
        .sort((a, b) => (b.championPoints ?? 0) - (a.championPoints ?? 0))
        .slice(0, 3),
    [masteryData]
  );

  return (
    <div className="toss-sidebar flex shrink-0 max-md:order-last flex-col gap-3 md:w-[17rem]">
      <div className="flex flex-col overflow-hidden rounded-xl border border-line bg-white">
        <div className="border-b border-line px-4 py-2.5">
          <div className="text-base font-bold text-ink">챔피언 숙련도</div>
        </div>
        <ul className="flex flex-col">
          {topMasteries.length > 0 ? (
            topMasteries.map((mastery, index) => (
              <li
                key={mastery.championId}
                className="flex items-center border-b border-line px-4 py-2 last:border-b-0"
              >
                <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-tint text-[13px] font-semibold text-primary">
                  {index + 1}
                </div>
                <FallbackImage
                  sources={[
                    getChampionMasteryIconUrl(mastery.championId),
                    "/sad-summoner.svg",
                  ]}
                  alt={mastery.championName}
                  width={40}
                  height={40}
                  className="ml-2.5 h-10 w-10 shrink-0 rounded-lg border border-line bg-tint object-cover"
                  placeholderClassName="ml-2.5 h-10 w-10 shrink-0 rounded-lg border border-line bg-tint"
                />
                <div className="ml-2.5 min-w-0 flex-1">
                  <div className="truncate font-bold text-ink">
                    {mastery.championName || "챔피언"}
                  </div>
                  <div className="text-[13px] font-medium text-muted">
                    Lv.{mastery.championLevel} ·{" "}
                    {mastery.championPoints?.toLocaleString()}점
                  </div>
                </div>
              </li>
            ))
          ) : (
            <li className="flex flex-col items-center px-5 py-7 text-center">
              <Image
                src="/sad-summoner.svg"
                alt="숙련도 없음"
                width={96}
                height={80}
                className="h-20 w-24 object-contain"
              />
              <div className="mt-2 text-sm font-semibold text-ink">
                숙련도 정보가 없어요
              </div>
              <div className="mt-1 text-[13px] font-medium text-muted">
                API 응답을 받으면 여기에 표시됩니다.
              </div>
            </li>
          )}
        </ul>
      </div>
      <div className="flex flex-col rounded-xl border border-line bg-white">
        <div className="border-b border-line px-4 py-2.5">
          <div className="text-base font-bold text-ink">
            선택 구간 모스트 챔피언
          </div>
          <div className="mt-1 text-[13px] text-muted">
            {matchSummary.games}게임 기준
          </div>
        </div>
        <ul className="flex flex-col">
          {matchSummary.topChampions.length > 0 ? (
            matchSummary.topChampions.map((champion) => (
              <li
                key={champion.championId}
                className="flex items-center border-b border-line px-4 py-2 last:border-b-0"
              >
                <Image
                  src={getChampionIconUrl(champion.championNameEn)}
                  alt={champion.championNameKo}
                  width={38}
                  height={38}
                  className="rounded-lg"
                />
                <div className="ml-2.5 flex min-w-0 flex-col py-0.5">
                  <div className="truncate font-semibold">
                    {champion.championNameKo}
                  </div>
                  <div className="text-sm text-faint">
                    KDA {champion.kda.toFixed(2)}
                  </div>
                </div>
                <div className="ml-auto flex flex-col text-right text-sm">
                  <div>{formatPercent(champion.winRate)}</div>
                  <div className="text-faint">{champion.games}게임</div>
                </div>
              </li>
            ))
          ) : (
            <li className="px-5 py-6 text-sm text-faint">
              선택한 구간의 전적이 없습니다.
            </li>
          )}
        </ul>
      </div>
    </div>
  );
}
