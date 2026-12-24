"use client";

import { ExternalLink, Loader2, Search } from "lucide-react";
import { FormEvent, useEffect, useMemo, useState } from "react";
import Image from "next/image";
import { ChampionPatchNotes } from "@/app/champions/[name]/_components/ChampionPatchNotes";
import {
  dataDragonApi,
  getDataDragonChampionIconUrl,
  type DataDragonChampion,
} from "@/services/dataDragonApi";
import { riotPatchNoteApi } from "@/services/riotPatchNoteApi";
import type { RiotPatchNoteSummary } from "@/types/riotPatchNotes";

type PatchNoteView = "all" | "champion";

type ChampionCandidate = DataDragonChampion;

const DEFAULT_CHAMPION: ChampionCandidate = {
  id: 67,
  nameKo: "베인",
  nameEn: "Vayne",
  imageFull: "Vayne.png",
};

const formatPatchDate = (value: string) => {
  if (!value) return "날짜 정보 없음";

  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;

  return new Intl.DateTimeFormat("ko-KR", {
    year: "numeric",
    month: "long",
    day: "numeric",
  }).format(date);
};

export default function PatchNotesPage() {
  const [activeView, setActiveView] = useState<PatchNoteView>("all");
  const [patches, setPatches] = useState<RiotPatchNoteSummary[]>([]);
  const [isPatchLoading, setIsPatchLoading] = useState(true);
  const [patchErrorMessage, setPatchErrorMessage] = useState("");
  const [champions, setChampions] = useState<ChampionCandidate[]>([]);
  const [query, setQuery] = useState("");
  const [selectedChampion, setSelectedChampion] =
    useState<ChampionCandidate>(DEFAULT_CHAMPION);
  const [isPickerOpen, setIsPickerOpen] = useState(false);

  useEffect(() => {
    let isCancelled = false;

    const loadPatchNotes = async () => {
      try {
        const result = await riotPatchNoteApi.getPatchNotes();
        if (isCancelled) return;

        setPatches(result.patches);
        setPatchErrorMessage("");
      } catch (error) {
        if (isCancelled) return;

        setPatchErrorMessage(
          error instanceof Error
            ? error.message
            : "전체 패치노트를 불러오지 못했습니다."
        );
      } finally {
        if (!isCancelled) {
          setIsPatchLoading(false);
        }
      }
    };

    void loadPatchNotes();

    return () => {
      isCancelled = true;
    };
  }, []);

  useEffect(() => {
    let isCancelled = false;

    const loadChampions = async () => {
      const nextChampions = await dataDragonApi.getChampions();

      if (isCancelled) return;

      setChampions(nextChampions);
    };

    loadChampions().catch((error) => {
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
    const nextChampions = normalizedQuery
      ? champions.filter(
          (champion) =>
            champion.nameKo.toLowerCase().includes(normalizedQuery) ||
            champion.nameEn.toLowerCase().includes(normalizedQuery)
        )
      : champions;

    return nextChampions.slice(0, 12);
  }, [champions, query]);

  const selectChampion = (champion: ChampionCandidate) => {
    setSelectedChampion(champion);
    setQuery(champion.nameKo);
    setIsPickerOpen(false);
  };

  const handleChampionSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();

    const normalizedQuery = query.trim();
    if (!normalizedQuery) return;

    const exactChampion = champions.find(
      (champion) =>
        champion.nameKo.toLowerCase() === normalizedQuery.toLowerCase() ||
        champion.nameEn.toLowerCase() === normalizedQuery.toLowerCase()
    );

    if (exactChampion) {
      selectChampion(exactChampion);
      return;
    }

    if (filteredChampions[0]) {
      selectChampion(filteredChampions[0]);
      return;
    }

    setSelectedChampion({
      id: 0,
      nameKo: normalizedQuery,
      nameEn: normalizedQuery,
      imageFull: "",
    });
    setIsPickerOpen(false);
  };

  return (
    <main className="min-h-screen bg-canvas px-4 py-8 text-ink">
      <div className="mx-auto flex w-full max-w-[90rem] flex-col gap-5">
        <section>
          <div className="flex flex-col gap-5 lg:flex-row lg:items-end lg:justify-between">
            <div>
              <h1 className="text-3xl font-bold tracking-tight lg:text-4xl">
                패치노트 아카이브
              </h1>
              <p className="mt-2 max-w-2xl break-keep text-sm leading-6 text-muted lg:text-base">
                공식 패치노트를 전체 흐름으로 보거나 챔피언별 변경 이력만 골라서 확인합니다.
              </p>
            </div>

            <div className="grid rounded-xl bg-white p-1 ring-1 ring-line sm:grid-cols-2">
              {[
                { id: "all", label: "전체 패치노트 보기" },
                { id: "champion", label: "챔피언 별로 보기" },
              ].map((view) => (
                <button
                  key={view.id}
                  type="button"
                  onClick={() => setActiveView(view.id as PatchNoteView)}
                  className={`h-11 rounded-lg px-5 text-sm font-semibold transition-all ${
                    activeView === view.id
                      ? "bg-primary text-white"
                      : "text-muted hover:bg-white"
                  }`}
                >
                  {view.label}
                </button>
              ))}
            </div>
          </div>
        </section>

        {activeView === "all" && (
          <section className="rounded-xl border border-line bg-white p-5">
            <div className="mb-4 flex flex-col gap-1 sm:flex-row sm:items-end sm:justify-between">
              <div>
                <h2 className="text-2xl font-bold">전체 패치노트</h2>
                <p className="mt-1 text-sm font-medium text-muted">
                  Riot 공식 패치노트 원문으로 이동할 수 있습니다.
                </p>
              </div>
              <span className="rounded-md bg-tint px-4 py-2 text-sm font-semibold text-muted">
                2026년 이후
              </span>
            </div>

            {isPatchLoading && (
              <div className="rounded-xl bg-subtle px-5 py-12 text-center text-sm font-medium text-muted">
                <Loader2 className="mx-auto h-8 w-8 animate-spin text-primary" />
                <p className="mt-3">공식 패치노트 목록을 불러오는 중입니다.</p>
              </div>
            )}

            {!isPatchLoading && patchErrorMessage && (
              <div className="rounded-xl bg-subtle px-5 py-12 text-center text-sm font-medium text-muted">
                {patchErrorMessage}
              </div>
            )}

            {!isPatchLoading && !patchErrorMessage && (
              <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
                {patches.map((patch) => (
                  <a
                    key={patch.url}
                    href={patch.url}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="group rounded-xl border border-line bg-subtle p-4 transition-all hover:bg-white"
                  >
                    <div className="flex items-start justify-between gap-3">
                      <span className="rounded-md bg-primary px-3 py-1 text-xs font-semibold text-white">
                        {patch.patchVersion}
                      </span>
                      <ExternalLink className="h-4 w-4 shrink-0 text-primary transition-transform group-hover:translate-x-0.5" />
                    </div>
                    <h3 className="mt-4 line-clamp-2 text-lg font-bold leading-tight">
                      {patch.title}
                    </h3>
                    <p className="mt-3 text-sm font-medium text-muted">
                      {formatPatchDate(patch.publishedAt)}
                    </p>
                  </a>
                ))}
              </div>
            )}
          </section>
        )}

        {activeView === "champion" && (
          <>
            <section className="rounded-xl border border-line bg-white p-5">
              <div className="mb-4">
                <h2 className="text-2xl font-bold">챔피언 별로 보기</h2>
                <p className="mt-1 text-sm font-medium text-muted">
                  챔피언을 검색하면 해당 챔피언이 언급된 공식 패치노트만 모아서 보여줍니다.
                </p>
              </div>

              <form
                onSubmit={handleChampionSubmit}
                className="relative flex w-full max-w-[42rem] items-center gap-2 rounded-xl border border-line bg-subtle p-2"
              >
                <div className="flex h-12 w-12 shrink-0 items-center justify-center overflow-hidden rounded-lg bg-tint ring-1 ring-line">
                  {selectedChampion.imageFull ? (
                    <Image
                      src={getDataDragonChampionIconUrl(selectedChampion.imageFull)}
                      alt={selectedChampion.nameKo}
                      width={48}
                      height={48}
                      sizes="48px"
                      className="h-full w-full object-cover"
                    />
                  ) : (
                    <Search className="h-5 w-5 text-primary" />
                  )}
                </div>
                <div className="flex min-w-0 flex-1 items-center gap-2 px-2">
                  <Search className="h-4 w-4 shrink-0 text-primary" />
                  <input
                    value={query}
                    onFocus={() => setIsPickerOpen(true)}
                    onChange={(event) => {
                      setQuery(event.target.value);
                      setIsPickerOpen(true);
                    }}
                    placeholder="챔피언 이름 입력"
                    className="min-w-0 flex-1 bg-transparent text-sm font-semibold text-ink outline-none placeholder:text-faint"
                  />
                </div>
                <button
                  type="submit"
                  className="h-11 shrink-0 rounded-md bg-primary px-5 text-sm font-semibold text-white transition-all hover:bg-primary"
                >
                  조회
                </button>

                {isPickerOpen && filteredChampions.length > 0 && (
                  <div className="absolute left-0 top-[calc(100%+0.75rem)] z-30 max-h-80 w-full overflow-y-auto rounded-xl border border-line bg-white p-2 shadow-pop">
                    {filteredChampions.map((champion) => (
                      <button
                        key={champion.id}
                        type="button"
                        onMouseDown={(event) => event.preventDefault()}
                        onClick={() => selectChampion(champion)}
                        className="flex w-full items-center gap-3 rounded-lg px-3 py-2 text-left transition-colors hover:bg-tint"
                      >
                        <Image
                          src={getDataDragonChampionIconUrl(champion.imageFull)}
                          alt={champion.nameKo}
                          width={40}
                          height={40}
                          sizes="40px"
                          className="h-10 w-10 rounded-lg object-cover"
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
                )}
              </form>
            </section>

            <ChampionPatchNotes championName={selectedChampion.nameKo} />
          </>
        )}
      </div>
    </main>
  );
}
