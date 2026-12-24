"use client";

import { memo, useMemo, useState } from "react";
import type { Spell } from "@/types/spell";
import type { Rune } from "@/types/rune";
import {
  formatAiScoreRank,
  getAiScoreRank,
  getAiScoreValue,
  getParticipantLabel,
  getParticipantTierBadgeClassName,
  getParticipantTierShortLabel,
  getTierMetaLabel,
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
import { MatchBuildPanel } from "./MatchBuildPanel";
import { MatchImage } from "./MatchImage";

type MatchDetailPanelProps = {
  match: Match;
  rune: Record<number, Rune> | null;
  spell: Record<number, Spell> | null;
  team1Lost: boolean;
  onSummonerClick: (gameName: string, tagLine: string) => void;
};

type MatchTeamTableProps = {
  currentPuuid: string;
  gameDuration: number;
  gameVersion?: string | null;
  isLost: boolean;
  playerIndexes: readonly MatchPlayerIndex[];
  players: Match["participants"];
  rune: Record<number, Rune> | null;
  spell: Record<number, Spell> | null;
  teamLabel: string;
  allParticipants: MatchParticipant[];
  onSummonerClick: (gameName: string, tagLine: string) => void;
};

type MatchParticipantRowProps = {
  aiScoreRank: number | null;
  gameDuration: number;
  gameVersion?: string | null;
  isCurrentSummoner: boolean;
  isLost: boolean;
  maxDamage: number;
  player: MatchParticipant;
  rune: Record<number, Rune> | null;
  spell: Record<number, Spell> | null;
  teamKills: number;
  onSummonerClick: (gameName: string, tagLine: string) => void;
};

const TEAM_ONE_PLAYERS = [0, 1, 2, 3, 4] as const;
const TEAM_TWO_PLAYERS = [5, 6, 7, 8, 9] as const;
const DETAIL_TABS = [
  { id: "summary", label: "ARCANE SCORE 분석" },
  { id: "timeline", label: "시간대별 분석" },
  { id: "build", label: "빌드" },
] as const;

type DetailTabId = (typeof DETAIL_TABS)[number]["id"];

const getParticipant = (
  players: Match["participants"],
  index: MatchPlayerIndex
) => players[`player${index}`];

const getParticipantItems = (player: MatchParticipant) => [
  player.item0,
  player.item1,
  player.item2,
  player.item3,
  player.item4,
  player.item5,
  player.item6,
];

export const MatchDetailPanel = memo(function MatchDetailPanel({
  match,
  rune,
  spell,
  team1Lost,
  onSummonerClick,
}: MatchDetailPanelProps) {
  const [activeTab, setActiveTab] = useState<DetailTabId>("summary");
  const allParticipants = useMemo(
    () => Object.values(match.participants),
    [match.participants]
  );

  return (
    <div className="overflow-hidden border-t border-line bg-subtle text-ink">
      <div className="flex gap-1 border-b border-line bg-subtle px-3 py-2">
        {DETAIL_TABS.map((tab) => {
          const isActive = activeTab === tab.id;

          return (
            <button
              key={tab.id}
              type="button"
              onClick={() => setActiveTab(tab.id)}
              className={
                isActive
                  ? "rounded-md bg-primary px-3 py-1.5 text-sm font-bold text-white"
                  : "rounded-md px-3 py-1.5 text-sm font-bold text-muted transition-colors hover:bg-tint hover:text-primary"
              }
            >
              {tab.label}
            </button>
          );
        })}
      </div>

      {activeTab === "summary" && (
        <>
          <MatchTeamTable
            allParticipants={allParticipants}
            currentPuuid={match.myData.puuid}
            gameDuration={match.metaData.gameDuration}
            gameVersion={match.metaData.gameVersion}
            isLost={team1Lost}
            playerIndexes={TEAM_ONE_PLAYERS}
            players={match.participants}
            rune={rune}
            spell={spell}
            teamLabel="블루팀"
            onSummonerClick={onSummonerClick}
          />

          <MatchTeamTable
            allParticipants={allParticipants}
            currentPuuid={match.myData.puuid}
            gameDuration={match.metaData.gameDuration}
            gameVersion={match.metaData.gameVersion}
            isLost={!team1Lost}
            playerIndexes={TEAM_TWO_PLAYERS}
            players={match.participants}
            rune={rune}
            spell={spell}
            teamLabel="레드팀"
            onSummonerClick={onSummonerClick}
          />
        </>
      )}

      {activeTab === "timeline" && (
        <div className="p-3">
          <div className="rounded-lg border border-line bg-white px-4 py-3 text-sm text-muted">
            시간대별 분석은 아직 준비 중입니다. 빌드 탭에서 타임라인 기반
            아이템/스킬 빌드를 먼저 확인할 수 있습니다.
          </div>
        </div>
      )}

      {activeTab === "build" && <MatchBuildPanel match={match} rune={rune} />}
    </div>
  );
});

const MatchTeamTable = memo(function MatchTeamTable({
  allParticipants,
  currentPuuid,
  gameDuration,
  gameVersion,
  isLost,
  playerIndexes,
  players,
  rune,
  spell,
  teamLabel,
  onSummonerClick,
}: MatchTeamTableProps) {
  const teamPlayers = playerIndexes.map((index) =>
    getParticipant(players, index)
  );
  const teamKills = teamPlayers.reduce((sum, player) => sum + player.kills, 0);
  // 두 팀을 바로 비교할 수 있게 10명 중 최고 피해량을 100%로 잡는다
  const maxDamage = Math.max(
    1,
    ...allParticipants.map((player) => player.totalDamageDealtToChampions ?? 0)
  );

  return (
    <div
      className={`overflow-x-auto ${isLost ? "bg-loss-soft" : "bg-win-soft"}`}
    >
      <table className="w-full min-w-[60rem] table-fixed text-sm tabular-nums text-ink">
        <colgroup>
          <col />
          <col className="w-[6.25rem]" />
          <col className="w-[7rem] min-[84rem]:w-[7.5rem]" />
          <col className="w-[9.5rem] min-[84rem]:w-[15rem]" />
          <col className="w-[4.5rem] min-[84rem]:w-[5.5rem]" />
          <col className="w-[4.5rem] min-[84rem]:w-[5.5rem]" />
          <col className="w-[13.5rem] min-[84rem]:w-[17rem]" />
        </colgroup>
        <thead>
          <tr
            className={`border-b text-[13px] text-ink ${
              isLost ? "border-loss-line" : "border-win-line"
            }`}
          >
            <th className="whitespace-nowrap py-2 pl-4 text-left font-bold">
              <span
                className={`mr-2 text-[15px] font-bold ${
                  isLost ? "text-loss" : "text-win"
                }`}
              >
                {isLost ? "패배" : "승리"}
              </span>
              {teamLabel} · {teamKills}킬
            </th>
            <th className="whitespace-nowrap text-xs font-bold">
              ARCANE SCORE
            </th>
            <th className="font-bold">KDA</th>
            <th className="px-3 text-left font-bold">챔피언 피해량</th>
            <th className="font-bold">CS</th>
            <th className="font-bold" title="제어 와드 · 설치 / 제거">
              와드
            </th>
            <th className="pr-4 text-right font-bold">아이템</th>
          </tr>
        </thead>
        <tbody>
          {teamPlayers.map((player) => (
            <MatchParticipantRow
              key={player.puuid}
              aiScoreRank={getAiScoreRank(allParticipants, player.puuid)}
              gameDuration={gameDuration}
              gameVersion={gameVersion}
              isCurrentSummoner={player.puuid === currentPuuid}
              isLost={isLost}
              maxDamage={maxDamage}
              player={player}
              rune={rune}
              spell={spell}
              teamKills={teamKills}
              onSummonerClick={onSummonerClick}
            />
          ))}
        </tbody>
      </table>
    </div>
  );
});

const MatchParticipantRow = memo(function MatchParticipantRow({
  aiScoreRank,
  gameDuration,
  gameVersion,
  isCurrentSummoner,
  isLost,
  maxDamage,
  player,
  rune,
  spell,
  teamKills,
  onSummonerClick,
}: MatchParticipantRowProps) {
  const csPerMin =
    gameDuration > 0 ? player.totalMinionKills / (gameDuration / 60) : 0;
  const killParticipation =
    teamKills > 0
      ? Math.round(((player.kills + player.assists) / teamKills) * 100)
      : 0;
  const damage = player.totalDamageDealtToChampions ?? 0;
  const primaryRuneId = player.rune?.mainRune?.mainRune?.id;
  const subRuneStyleId = player.rune?.subRune?.styleId;
  const smallIcons = [
    {
      alt: "소환사 주문 1",
      src: getSpellIconUrl(spell?.[player.summoner1Id]?.imageFull, gameVersion),
    },
    {
      alt: "핵심 룬",
      src: getRuneIconUrl(
        primaryRuneId ? rune?.[primaryRuneId]?.icon : undefined
      ),
    },
    {
      alt: "소환사 주문 2",
      src: getSpellIconUrl(spell?.[player.summoner2Id]?.imageFull, gameVersion),
    },
    {
      alt: "보조 룬",
      src: getRuneIconUrl(
        subRuneStyleId ? rune?.[subRuneStyleId]?.icon : undefined
      ),
    },
  ];

  return (
    <tr
      className={`border-b border-ink/5 text-center last:border-b-0 ${
        isCurrentSummoner ? "bg-white" : ""
      }`}
    >
      <td className="py-1.5 pl-4">
        <div className="flex min-w-0 items-center gap-2">
          <div className="relative shrink-0">
            <MatchImage
              src={getChampionIconUrl(player.championNameEn, gameVersion)}
              fallbackSrc={getChampionFallbackIconUrl(player.championId)}
              alt={player.championNameKo || player.championNameEn}
              width={44}
              height={44}
              className="h-11 w-11 rounded-md"
            />
            <span className="absolute -bottom-0.5 -right-0.5 min-w-[18px] rounded bg-ink px-0.5 text-center text-[11px] font-semibold leading-[18px] text-white">
              {player.champLevel}
            </span>
          </div>
          <div className="grid shrink-0 grid-cols-2 gap-0.5">
            {smallIcons.map((icon) => (
              <MatchImage
                key={icon.alt}
                src={icon.src}
                alt={icon.alt}
                width={21}
                height={21}
                className="h-[21px] w-[21px] rounded"
                placeholderClassName="rounded bg-ink/5"
              />
            ))}
          </div>
          <button
            type="button"
            className="group ml-1 min-w-0 flex-1 text-left"
            title={getParticipantLabel(player)}
            onClick={() => onSummonerClick(player.gameName, player.tagLine)}
          >
            <span className="block truncate text-[15px] font-semibold leading-5 group-hover:text-primary">
              {player.gameName}
              <span className="ml-1 text-[13px] font-normal text-muted">
                #{player.tagLine}
              </span>
            </span>
            <span className="mt-0.5 flex items-center gap-1 whitespace-nowrap text-xs text-muted">
              <span
                className={`${getParticipantTierBadgeClassName(player)} h-[18px]!`}
              >
                {getParticipantTierShortLabel(player)}
              </span>
              {getTierMetaLabel(player)}
            </span>
          </button>
        </div>
      </td>
      <td>
        <div className="text-lg font-bold leading-5">
          {getAiScoreValue(player) ?? "미계산"}
        </div>
        <div
          className={`text-[13px] font-bold ${
            aiScoreRank === 1 ? "text-primary" : "text-ink"
          }`}
        >
          {formatAiScoreRank(aiScoreRank)}
        </div>
      </td>
      <td>
        <div className="text-[15px] font-semibold leading-5">
          {player.kills} / <span className="text-loss">{player.deaths}</span> /{" "}
          {player.assists}
        </div>
        <div className="text-[13px] text-muted">
          {(player.kda ?? 0).toFixed(2)} · {killParticipation}%
        </div>
      </td>
      <td className="px-3">
        <div className="flex items-center gap-2.5">
          <div className="h-3.5 flex-1 overflow-hidden rounded-sm bg-ink/8">
            <div
              className={`h-full rounded-sm ${isLost ? "bg-loss" : "bg-win"}`}
              style={{ width: `${(damage / maxDamage) * 100}%` }}
            />
          </div>
          <span
            className={`w-14 text-right text-[15px] ${
              damage === maxDamage ? "font-bold" : "font-medium"
            }`}
          >
            {damage.toLocaleString()}
          </span>
        </div>
      </td>
      <td>
        <div className="text-[15px] font-semibold leading-5">
          {player.totalMinionKills}
        </div>
        <div className="text-[13px] text-muted">분당 {csPerMin.toFixed(1)}</div>
      </td>
      <td>
        <div className="text-[15px] font-semibold leading-5">
          {player.visionWardsBoughtInGame}
        </div>
        <div className="text-[13px] text-muted">
          {player.wardPlaced} / {player.wardKilled}
        </div>
      </td>
      <td className="pr-4">
        <div className="flex justify-end gap-[3px]">
          {getParticipantItems(player).map((itemId, index) =>
            itemId > 0 ? (
              <MatchImage
                key={index}
                src={getItemIconUrl(itemId, gameVersion)}
                alt={`아이템 ${index + 1}`}
                width={32}
                height={32}
                className="h-[26px] w-[26px] rounded-md min-[84rem]:h-8 min-[84rem]:w-8"
              />
            ) : (
              <div
                key={index}
                className="h-[26px] w-[26px] rounded-md bg-ink/8 min-[84rem]:h-8 min-[84rem]:w-8"
              />
            )
          )}
        </div>
      </td>
    </tr>
  );
});
