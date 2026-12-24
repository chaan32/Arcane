import { apiJson } from "@/services/apiClient";

export type LanePositionValue = "top" | "jug" | "mid" | "adc" | "sup";

export interface ChampionTier {
  championId?: number;
  championNameEn: string;
  championName: string;
  championImageFull?: string;
  version?: string | null;
  tier: number | null;
  score: number;
  winRate: number;
  games?: number;
  scoreDiff: number;
}

export interface ChampionSummary {
  championId?: number;
  championNameEn: string;
  championName: string;
  championImageFull?: string;
  version?: string | null;
}

export type LaneTierData = Record<LanePositionValue, ChampionTier[]>;

export const createEmptyLaneTierData = (): LaneTierData => ({
  top: [],
  jug: [],
  mid: [],
  adc: [],
  sup: [],
});

export const statisticsApi = {
  getChampionTier: async (
    position: LanePositionValue
  ): Promise<ChampionTier[]> => {
    const tiers = await apiJson<ChampionTier[]>(
      `/api/v1/analysis/tier/${position}`,
      { method: "GET" }
    );

    // 응답의 카운터 챔피언 등은 화면에서 쓰지 않으므로, 서버가 보내는 HTML에 실리지 않게 뺀다
    return tiers.map((champion) => ({
      championId: champion.championId,
      championNameEn: champion.championNameEn,
      championName: champion.championName,
      championImageFull: champion.championImageFull,
      version: champion.version,
      tier: champion.tier,
      score: champion.score,
      winRate: champion.winRate,
      games: champion.games,
      scoreDiff: champion.scoreDiff,
    }));
  },

  getAllLaneTiers: async (): Promise<LaneTierData> => {
    const positions = Object.keys(
      createEmptyLaneTierData()
    ) as LanePositionValue[];
    const entries = await Promise.all(
      positions.map(async (position) => {
        const result = await statisticsApi.getChampionTier(position);
        return [position, result] as const;
      })
    );

    return entries.reduce<LaneTierData>((acc, [position, result]) => {
      acc[position] = result;
      return acc;
    }, createEmptyLaneTierData());
  },

  getAllChampions: (): Promise<ChampionSummary[]> =>
    apiJson<ChampionSummary[]>("/api/v1/analysis/champions/all", {
      method: "GET",
    }),
};

// 서버의 미리 받기와 화면이 같은 키를 써야 받아 둔 데이터를 그대로 쓴다
export const allLaneTiersQuery = {
  queryKey: ["championTiers", "all"],
  queryFn: statisticsApi.getAllLaneTiers,
  staleTime: 1000 * 60 * 5,
};

export const allChampionsQuery = {
  queryKey: ["champions", "all"],
  queryFn: statisticsApi.getAllChampions,
  staleTime: 1000 * 60 * 30,
};
