import type { MatchFilterKey } from "../_components/MatchListControls";
import type { Match } from "../_types/summonerTypes";

const queue = [
  { id: 420, name: "솔로랭크" },
  { id: 440, name: "자유랭크" },
  { id: 400, name: "일반" },
  { id: 430, name: "일반" },
  { id: 450, name: "칼바람 나락" },
  { id: 700, name: "격전" },
  { id: 900, name: "URF" },
  { id: 1020, name: "단일 챔피언" },
  { id: 1400, name: "궁극기 주문서" },
  { id: 2000, name: "튜토리얼" },
  { id: 1700, name: "아레나" },
];

const normalQueueIds = new Set([400, 430]);

export const getQueueName = (queueId: number): string =>
  queue.find((item) => item.id === queueId)?.name || "기타";

export const getMatchFilterKey = (queueId: number): MatchFilterKey => {
  if (queueId === 420) return "solo";
  if (queueId === 440) return "flex";
  if (normalQueueIds.has(queueId)) return "normal";
  return "other";
};

const getPositionLabel = (position?: string): string => {
  const normalized = (position || "").toUpperCase();
  const labels: Record<string, string> = {
    TOP: "탑",
    JUNGLE: "정글",
    MIDDLE: "미드",
    MID: "미드",
    BOTTOM: "원딜",
    ADC: "원딜",
    UTILITY: "서폿",
    SUPPORT: "서폿",
  };

  return labels[normalized] || "기타";
};

const positionRoleConfigs = [
  { label: "탑", icon: "/positions/top.svg" },
  { label: "정글", icon: "/positions/jungle.svg" },
  { label: "미드", icon: "/positions/mid.svg" },
  { label: "원딜", icon: "/positions/bottom.svg" },
  { label: "서폿", icon: "/positions/support.svg" },
];

export const buildMatchSummary = (matches: Match[]) => {
  const championMap = new Map<
    number,
    {
      championId: number;
      championNameEn: string;
      championNameKo: string;
      games: number;
      wins: number;
      kills: number;
      deaths: number;
      assists: number;
    }
  >();
  const positionMap = new Map<string, number>();

  let wins = 0;
  let kills = 0;
  let deaths = 0;
  let assists = 0;
  let aiScoreSum = 0;
  let aiScoreCount = 0;

  matches.forEach((match) => {
    const current = championMap.get(match.myData.championId) || {
      championId: match.myData.championId,
      championNameEn: match.myData.championNameEn,
      championNameKo: match.myData.championNameKo,
      games: 0,
      wins: 0,
      kills: 0,
      deaths: 0,
      assists: 0,
    };

    current.games += 1;
    current.wins += match.myData.win ? 1 : 0;
    current.kills += match.myData.kills;
    current.deaths += match.myData.deaths;
    current.assists += match.myData.assists;
    championMap.set(match.myData.championId, current);

    wins += match.myData.win ? 1 : 0;
    kills += match.myData.kills;
    deaths += match.myData.deaths;
    assists += match.myData.assists;
    const score = match.myData.ourScore;
    if (typeof score === "number" && Number.isFinite(score) && score >= 0 && score <= 100) {
      aiScoreSum += score;
      aiScoreCount += 1;
    }

    const position = getPositionLabel(match.myData.teamPosition);
    positionMap.set(position, (positionMap.get(position) || 0) + 1);
  });

  const games = matches.length;
  const losses = games - wins;
  const winRate = games > 0 ? (wins / games) * 100 : 0;
  const kda = deaths > 0 ? (kills + assists) / deaths : kills + assists;
  const averageAiScore = aiScoreCount > 0 ? aiScoreSum / aiScoreCount : null;

  const champions = Array.from(championMap.values())
    .sort((a, b) => b.games - a.games || b.wins - a.wins || b.kills - a.kills)
    .map((champion) => ({
      ...champion,
      winRate: champion.games > 0 ? (champion.wins / champion.games) * 100 : 0,
      kda:
        champion.deaths > 0
          ? (champion.kills + champion.assists) / champion.deaths
          : champion.kills + champion.assists,
    }));
  const topChampions = champions.slice(0, 3);

  const positionGames = positionRoleConfigs.reduce(
    (sum, position) => sum + (positionMap.get(position.label) || 0),
    0
  );

  const positionDistribution = positionRoleConfigs.map((position) => {
    const count = positionMap.get(position.label) || 0;

    return {
      ...position,
      count,
      percent: positionGames > 0 ? (count / positionGames) * 100 : 0,
    };
  });

  return {
    games,
    wins,
    losses,
    winRate,
    kills,
    deaths,
    assists,
    kda,
    averageAiScore,
    champions,
    topChampions,
    positionGames,
    positionDistribution,
  };
};

export type MatchSummary = ReturnType<typeof buildMatchSummary>;
