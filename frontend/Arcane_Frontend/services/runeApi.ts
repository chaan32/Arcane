import { apiJson } from "@/services/apiClient";
import type { Rune, RuneTreePath } from "@/types/rune";

// 룬 경로와 룬을 ID로 바로 찾을 수 있게 펼친다
export const toRuneMap = (tree: RuneTreePath[]): Record<number, Rune> =>
  Object.fromEntries(
    tree.flatMap((path) => [
      [path.id, { ...path, description: "" }] as const,
      ...path.slots.flatMap((slot) =>
        slot.runes.map((rune) => [rune.id, rune] as const)
      ),
    ])
  );

export const runeApi = {
  getRuneTree: async (): Promise<RuneTreePath[]> => {
    return apiJson<RuneTreePath[]>("/api/v1/rune/tree");
  },
};
