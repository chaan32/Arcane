"use client";

import { Search } from "lucide-react";
import Image from "next/image";
import { useEffect, useMemo, useState } from "react";
import {
  dataDragonApi,
  getDataDragonChampionIconUrl,
} from "@/services/dataDragonApi";
import type { GuideChampion } from "@/types/community";

interface ChampionGuidePickerProps {
  selectedChampion: GuideChampion | null;
  onSelect: (champion: GuideChampion) => void;
}

export default function ChampionGuidePicker({
  selectedChampion,
  onSelect,
}: ChampionGuidePickerProps) {
  const [champions, setChampions] = useState<GuideChampion[]>([]);
  const [query, setQuery] = useState("");
  const [isOpen, setIsOpen] = useState(false);

  useEffect(() => {
    let isCancelled = false;

    const fetchChampions = async () => {
      const nextChampions = await dataDragonApi.getChampions();

      if (isCancelled) return;

      setChampions(nextChampions);
    };

    fetchChampions().catch((error) => {
      if (!isCancelled) {
        console.error("챔피언 목록 요청 실패:", error);
      }
    });

    return () => {
      isCancelled = true;
    };
  }, []);

  const filteredChampions = useMemo(() => {
    const normalizedQuery = query.trim().toLowerCase();

    if (!normalizedQuery) return champions;

    return champions.filter(
      (champion) =>
        champion.nameKo.toLowerCase().includes(normalizedQuery) ||
        champion.nameEn.toLowerCase().includes(normalizedQuery)
    );
  }, [champions, query]);

  return (
    <div className="relative">
      <button
        type="button"
        onClick={() => setIsOpen((current) => !current)}
        className="flex w-full items-center gap-3 rounded-xl border border-line bg-white px-4 py-3 text-left transition-colors hover:bg-subtle"
      >
        {selectedChampion ? (
          <Image
            src={getDataDragonChampionIconUrl(selectedChampion.imageFull)}
            alt={selectedChampion.nameKo}
            width={44}
            height={44}
            sizes="44px"
            className="h-11 w-11 rounded-lg object-cover"
          />
        ) : (
          <div className="h-11 w-11 rounded-lg bg-tint" />
        )}
        <div className="min-w-0">
          <div className="text-xs font-semibold text-muted">챔피언 선택</div>
          <div className="truncate text-base font-bold text-ink">
            {selectedChampion
              ? selectedChampion.nameKo
              : "공략할 챔피언을 골라주세요"}
          </div>
        </div>
      </button>

      {isOpen && (
        <div className="absolute left-0 top-[calc(100%+0.75rem)] z-40 w-full overflow-hidden rounded-xl border border-line bg-white shadow-pop">
          <div className="flex items-center gap-2 border-b border-line bg-subtle px-4 py-3">
            <Search className="h-4 w-4 text-primary" />
            <input
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="챔피언 검색"
              className="min-w-0 flex-1 bg-transparent text-sm font-medium text-ink outline-none placeholder:text-faint"
            />
          </div>
          <div className="max-h-72 overflow-y-auto p-2">
            {filteredChampions.map((champion) => (
              <button
                key={champion.id}
                type="button"
                onClick={() => {
                  onSelect(champion);
                  setIsOpen(false);
                  setQuery("");
                }}
                className="flex w-full items-center gap-3 rounded-lg px-3 py-2 text-left transition-colors hover:bg-tint"
              >
                <Image
                  src={getDataDragonChampionIconUrl(champion.imageFull)}
                  alt={champion.nameKo}
                  width={36}
                  height={36}
                  sizes="36px"
                  className="h-9 w-9 rounded-lg object-cover"
                />
                <span className="font-bold text-ink">
                  {champion.nameKo}
                </span>
                <span className="ml-auto text-xs font-medium text-muted">
                  {champion.nameEn}
                </span>
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
