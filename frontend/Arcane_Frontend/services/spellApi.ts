import { apiJson } from "@/services/apiClient";
import type { Spell } from "@/types/spell";

const BULK_LIMIT = 50;

export const spellApi = {
  /**
   * 여러 소환사 주문 ID에 대한 데이터 가져오기
   */
  fetchSpellsByIds: async (
    spellIds: number[]
  ): Promise<Record<number, Spell>> => {
    const uniqueIds = [...new Set(spellIds.filter((id) => id !== undefined))];
    const spellData: Record<number, Spell> = {};
    if (uniqueIds.length === 0) return spellData;

    try {
      // 주문마다 요청하지 않고 한 번에 받는다. 서버는 한 번에 50개까지 받는다.
      for (let i = 0; i < uniqueIds.length; i += BULK_LIMIT) {
        const chunk = uniqueIds.slice(i, i + BULK_LIMIT);
        const spells = await apiJson<Spell[]>(
          `/api/v1/summoner-spell?ids=${chunk.join(",")}`,
          { method: "GET" }
        );
        for (const spell of spells ?? []) {
          spellData[spell.spellId] = spell;
        }
      }
      return spellData;
    } catch (error) {
      // 일괄 조회를 아직 지원하지 않는 서버(프런트가 먼저 배포된 경우)에서는 예전처럼 하나씩 받는다
      console.warn("소환사 주문 일괄 조회에 실패해 개별 조회로 대체합니다:", error);
    }

    await Promise.all(
      uniqueIds.map(async (spellId) => {
        try {
          const result = await apiJson<Spell | undefined>(
            `/api/v1/summoner-spell/${spellId}`,
            { method: "GET" }
          );
          if (result) {
            spellData[spellId] = result;
          }
        } catch (error) {
          console.error(`Error fetching spell ${spellId}:`, error);
        }
      })
    );

    return spellData;
  },

  /**
   * 빌드 데이터에서 소환사 주문 ID 추출
   */
  extractSpellIds: (
    build:
      | {
          summoner1Id?: number;
          summoner2Id?: number;
          summoner3Id?: number;
          summoner4Id?: number;
        }
      | undefined
  ): number[] => {
    if (!build) return [];

    return [
      build.summoner1Id,
      build.summoner2Id,
      build.summoner3Id,
      build.summoner4Id,
    ].filter((id): id is number => id !== undefined);
  },

};
