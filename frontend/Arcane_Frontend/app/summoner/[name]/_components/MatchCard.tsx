"use client";

import { memo, useMemo } from "react";
import dynamic from "next/dynamic";
import { ChevronDown } from "lucide-react";
import type { Spell } from "@/types/spell";
import type { Rune } from "@/types/rune";
import {
  formatAiScoreRank,
  formatGameDuration,
  getAiScoreRank,
  getAiScoreValue,
  getParticipantSummaryLabel,
  getParticipantTierBadgeClassName,
  getParticipantTierShortLabel,
  getTimeAgo,
} from "../_lib/summonerFormatters";
import type {
  Match,
  MatchParticipant,
  MatchPlayerIndex,
} from "../_types/summonerTypes";
import {
  getChampionFallbackIconUrl,
  getChampionIconUrl,
  getItemIconUrl,
  getRuneIconUrl,
  getSpellIconUrl,
} from "../_lib/summonerImageUrls";
import { MatchImage } from "./MatchImage";

const MatchDetailPanel = dynamic(() =>
  import("./MatchDetailPanel").then((module) => module.MatchDetailPanel)
);

type MatchCardProps = {
  isExpanded: boolean;
  match: Match;
  queueName: string;
  rune: Record<number, Rune> | null;
  spell: Record<number, Spell> | null;
  onSummonerClick: (gameName: string, tagLine: string) => void;
  onToggleExpand: (matchId: string) => void;
};

type MatchParticipantSummaryListProps = {
  currentPuuid: string;
  gameVersion?: string | null;
  playerIndexes: readonly MatchPlayerIndex[];
  players: Match["participants"];
  title: string;
  onSummonerClick: (gameName: string, tagLine: string) => void;
};

const TEAM_ONE_PLAYERS = [0, 1, 2, 3, 4] as const;
const TEAM_TWO_PLAYERS = [5, 6, 7, 8, 9] as const;

const getMatchItems = (match: Match): number[] => [
  match.myData.item0,
  match.myData.item1,
  match.myData.item2,
  match.myData.item6,
  match.myData.item3,
  match.myData.item4,
  match.myData.item5,
];

const getParticipant = (
  players: Match["participants"],
  index: MatchPlayerIndex
) => players[`player${index}`];

const getMultiKillLabel = (match: Match) => {
  if (match.myData.pentaKills > 0) return "펜타 킬";
  if (match.myData.quadraKills > 0) return "쿼드라 킬";
  if (match.myData.tripleKills > 0) return "트리플 킬";
  if (match.myData.doubleKills > 0) return "더블 킬";

  return "";
};

const getMatchTone = (isWin: boolean) =>
  isWin
    ? {
        card: "border-win-line",
        summary: "border-l-win bg-win-soft",
        text: "text-win",
        bar: "bg-win",
        divider: "border-win-line",
        expand: "bg-win-line/50 text-win hover:bg-win-line",
      }
    : {
        card: "border-loss-line",
        summary: "border-l-loss bg-loss-soft",
        text: "text-loss",
        bar: "bg-loss",
        divider: "border-loss-line",
        expand: "bg-loss-line/50 text-loss hover:bg-loss-line",
      };

const ICON_CLASS = "h-[27px] w-[27px] rounded-md";

export const MatchCard = memo(function MatchCard({
  isExpanded,
  match,
  queueName,
  rune,
  spell,
  onSummonerClick,
  onToggleExpand,
}: MatchCardProps) {
  const allParticipants = useMemo(
    () => Object.values(match.participants),
    [match.participants]
  );
  const isMyTeamOne = TEAM_ONE_PLAYERS.some(
    (index) =>
      getParticipant(match.participants, index).puuid === match.myData.puuid
  );
  const team1Lost = isMyTeamOne ? !match.myData.win : match.myData.win;
  const myAiScoreRank = getAiScoreRank(allParticipants, match.myData.puuid);
  const matchTone = getMatchTone(match.myData.win);
  const gameVersion = match.metaData.gameVersion;
  const myAiScore = getAiScoreValue(match.myData);
  const isShining = (myAiScore ?? -1) >= 90;
  const multiKillLabel = getMultiKillLabel(match);
  const myTeamKills = (
    isMyTeamOne ? TEAM_ONE_PLAYERS : TEAM_TWO_PLAYERS
  ).reduce<number>(
    (sum, index) => sum + getParticipant(match.participants, index).kills,
    0
  );
  const killParticipation =
    myTeamKills > 0
      ? Math.round(
          ((match.myData.kills + match.myData.assists) / myTeamKills) * 100
        )
      : 0;
  const csPerMinute =
    match.metaData.gameDuration > 0
      ? match.myData.totalMinionKills / (match.metaData.gameDuration / 60)
      : 0;
  const damage = match.myData.totalDamageDealtToChampions ?? 0;
  const maxDamage = Math.max(
    1,
    ...allParticipants.map((player) => player.totalDamageDealtToChampions ?? 0)
  );

  return (
    <div
      className={`overflow-hidden rounded-lg bg-white [contain-intrinsic-size:auto_8.5rem] [content-visibility:auto] ${isShining ? "arcane-shine" : `border ${matchTone.card}`}`}
    >
      <div
        className={`flex border-l-[6px] ${matchTone.summary} ${isShining ? "arcane-shine-row" : ""}`}
      >
        <div className="grid min-w-0 flex-1 gap-x-4 gap-y-3 px-3 py-2.5 min-[84rem]:grid-cols-[auto_minmax(0,1fr)]">
          <div className="flex min-w-0 flex-wrap items-center gap-3 min-[84rem]:flex-nowrap">
            <div className="w-[4.75rem] shrink-0 text-sm leading-5">
              <div className={`truncate font-bold ${matchTone.text}`}>
                {queueName}
              </div>
              <div className="text-muted">
                {getTimeAgo(match.metaData.gameEndTimestamp)}
              </div>
              <div className={`my-1.5 w-10 border-t ${matchTone.divider}`} />
              <div className={`font-bold ${matchTone.text}`}>
                {match.myData.win ? "승리" : "패배"}
              </div>
              <div className="tabular-nums text-muted">
                {formatGameDuration(match.metaData.gameDuration)}
              </div>
            </div>

            <div className="flex shrink-0 items-center gap-1.5">
              <div className="relative shrink-0">
                {isShining && (
                  <span
                    role="img"
                    aria-label="ARCANE SCORE 90점 이상"
                    title="ARCANE SCORE 90점 이상"
                    className="absolute -left-2.5 -top-4 z-10 -rotate-12 text-2xl leading-none"
                  >
                    👑
                  </span>
                )}
                <MatchImage
                  src={getChampionIconUrl(
                    match.myData.championNameEn,
                    gameVersion
                  )}
                  fallbackSrc={getChampionFallbackIconUrl(
                    match.myData.championId
                  )}
                  alt={`${match.myData.championNameKo || match.myData.championNameEn} 챔피언`}
                  width={72}
                  height={72}
                  className="h-[72px] w-[72px] rounded-lg object-cover"
                />
                <span className="absolute -bottom-1 -right-1 flex h-5 min-w-5 items-center justify-center rounded bg-ink px-1 text-[11px] font-semibold text-white">
                  {match.myData.champLevel}
                </span>
              </div>
              <div className="grid grid-cols-2 gap-1">
                <MatchImage
                  src={getSpellIconUrl(
                    spell?.[match.myData.summoner1Id]?.imageFull,
                    gameVersion
                  )}
                  alt="소환사 주문 1"
                  width={27}
                  height={27}
                  className={ICON_CLASS}
                  placeholderClassName="rounded-md bg-ink/5"
                />
                <MatchImage
                  src={getRuneIconUrl(rune?.[match.myData.primaryStyle]?.icon)}
                  alt="주 룬"
                  width={27}
                  height={27}
                  className={ICON_CLASS}
                  placeholderClassName="rounded-md bg-ink/5"
                />
                <MatchImage
                  src={getSpellIconUrl(
                    spell?.[match.myData.summoner2Id]?.imageFull,
                    gameVersion
                  )}
                  alt="소환사 주문 2"
                  width={27}
                  height={27}
                  className={ICON_CLASS}
                  placeholderClassName="rounded-md bg-ink/5"
                />
                <MatchImage
                  src={getRuneIconUrl(rune?.[match.myData.subStyle]?.icon)}
                  alt="보조 룬"
                  width={27}
                  height={27}
                  className={ICON_CLASS}
                  placeholderClassName="rounded-md bg-ink/5"
                />
              </div>
            </div>

            <div className="w-28 shrink-0">
              <div className="flex gap-0.5 text-[1.4rem] font-bold leading-none tabular-nums text-ink">
                <span>{match.myData.kills}</span>
                <span className="font-medium opacity-35">/</span>
                <span className="text-loss">{match.myData.deaths}</span>
                <span className="font-medium opacity-35">/</span>
                <span>{match.myData.assists}</span>
              </div>
              <div className="mt-1.5 text-sm font-bold tabular-nums text-ink">
                KDA {(match.myData.kda ?? 0).toFixed(2)}
              </div>
              {multiKillLabel && (
                <span
                  className={`mt-1.5 inline-block rounded px-1.5 py-0.5 text-xs font-semibold text-white ${matchTone.bar}`}
                >
                  {multiKillLabel}
                </span>
              )}
            </div>

            <div className="grid shrink-0 grid-cols-4 gap-[3px]">
              {getMatchItems(match).map((itemId, index) =>
                itemId > 0 ? (
                  <MatchImage
                    key={`${match.metaData.matchId}-item-${index}`}
                    src={getItemIconUrl(itemId, gameVersion)}
                    alt={`item ${index + 1}`}
                    width={30}
                    height={30}
                    className="h-[30px] w-[30px] rounded-md"
                  />
                ) : (
                  <div
                    key={`${match.metaData.matchId}-empty-item-${index}`}
                    className="h-[30px] w-[30px] rounded-md bg-ink/8"
                    aria-label={`empty item ${index + 1}`}
                  />
                )
              )}
            </div>

            <dl className="grid w-[7.5rem] shrink-0 grid-cols-[auto_1fr] gap-x-2 gap-y-0.5 text-sm tabular-nums">
              <dt className="font-bold text-ink">킬관여</dt>
              <dd className="text-right font-bold text-ink">
                {killParticipation}%
              </dd>
              <dt className="font-bold text-ink">CS</dt>
              <dd className="text-right font-bold text-ink">
                {match.myData.totalMinionKills}{" "}
                <span className="font-medium text-muted">
                  ({csPerMinute.toFixed(1)})
                </span>
              </dd>
              <dt className="font-bold text-ink">피해량</dt>
              <dd className="text-right font-bold text-ink">
                {damage.toLocaleString()}
              </dd>
              <dd
                className="col-span-2 mt-0.5 h-1 overflow-hidden rounded-full bg-ink/10"
                title="게임 내 최고 피해량 대비"
              >
                <div
                  className={`h-full ${matchTone.bar}`}
                  style={{ width: `${(damage / maxDamage) * 100}%` }}
                />
              </dd>
            </dl>

            <div className="w-[5.5rem] shrink-0">
              <div className={`flex flex-col items-center`}>
                <span className="whitespace-nowrap text-[11px] font-bold leading-none text-ink">
                  ARCANE SCORE
                </span>
                <span
                  className={`mt-1 whitespace-nowrap font-bold leading-none tabular-nums ${myAiScore === null ? "text-lg" : "text-[2.1rem]"} ${matchTone.text}`}
                >
                  {myAiScore ?? "미계산"}
                </span>
                <span className="mt-1 text-sm font-bold leading-none text-ink">
                  {formatAiScoreRank(myAiScoreRank)}
                </span>
              </div>
            </div>
          </div>

          <div className="grid min-w-0 grid-cols-2 gap-x-2">
            <MatchParticipantSummaryList
              currentPuuid={match.myData.puuid}
              gameVersion={gameVersion}
              playerIndexes={TEAM_ONE_PLAYERS}
              players={match.participants}
              title={isMyTeamOne ? "우리 팀" : "상대 팀"}
              onSummonerClick={onSummonerClick}
            />
            <MatchParticipantSummaryList
              currentPuuid={match.myData.puuid}
              gameVersion={gameVersion}
              playerIndexes={TEAM_TWO_PLAYERS}
              players={match.participants}
              title={isMyTeamOne ? "상대 팀" : "우리 팀"}
              onSummonerClick={onSummonerClick}
            />
          </div>
        </div>

        <button
          type="button"
          onClick={() => onToggleExpand(match.metaData.matchId)}
          className={`flex w-9 shrink-0 items-center justify-center transition-colors ${matchTone.expand}`}
          aria-expanded={isExpanded}
          aria-label={isExpanded ? "전적 상세 닫기" : "전적 상세 보기"}
        >
          <ChevronDown
            className={`h-5 w-5 transition-transform ${
              isExpanded ? "rotate-180" : ""
            }`}
          />
        </button>
      </div>

      {isExpanded && (
        <MatchDetailPanel
          match={match}
          rune={rune}
          spell={spell}
          team1Lost={team1Lost}
          onSummonerClick={onSummonerClick}
        />
      )}
    </div>
  );
});

const MatchParticipantSummaryList = memo(function MatchParticipantSummaryList({
  currentPuuid,
  gameVersion,
  playerIndexes,
  players,
  title,
  onSummonerClick,
}: MatchParticipantSummaryListProps) {
  return (
    <div
      role="group"
      aria-label={title}
      className="flex min-w-0 flex-col justify-center gap-px"
    >
      {playerIndexes.map((playerIndex) => {
        const player: MatchParticipant = getParticipant(players, playerIndex);
        const isCurrentSummoner = player.puuid === currentPuuid;

        return (
          <button
            key={playerIndex}
            type="button"
            className={`flex h-6 min-w-0 items-center gap-1.5 rounded px-1 text-left text-[13px] transition-colors hover:bg-white hover:text-primary ${
              isCurrentSummoner ? "bg-white font-bold text-ink" : "text-ink/80"
            }`}
            title={`${player.gameName}#${player.tagLine}`}
            onClick={() => onSummonerClick(player.gameName, player.tagLine)}
          >
            <MatchImage
              src={getChampionIconUrl(player.championNameEn, gameVersion)}
              fallbackSrc={getChampionFallbackIconUrl(player.championId)}
              alt={player.championNameKo || player.championNameEn}
              width={20}
              height={20}
              className="h-5 w-5 shrink-0 rounded"
            />
            <span
              className={`${getParticipantTierBadgeClassName(player)} h-4! min-w-4! px-1! text-[10px]!`}
            >
              {getParticipantTierShortLabel(player)}
            </span>
            <span className="min-w-0 truncate">
              {getParticipantSummaryLabel(player)}
            </span>
          </button>
        );
      })}
    </div>
  );
});
