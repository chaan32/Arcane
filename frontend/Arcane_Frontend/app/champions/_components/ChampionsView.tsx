"use client";

import { Loader2, Search } from "lucide-react";
import { Fragment, memo, useCallback, useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import Image from "next/image";
import Link from "next/link";
import LoadError from "@/components/common/LoadError";
import { DDRAGON_VERSION, getChampionIconUrl } from "@/services/dataDragonApi";
import {
  allChampionsQuery,
  allLaneTiersQuery,
  createEmptyLaneTierData,
  statisticsApi,
  type ChampionSummary,
  type ChampionTier,
  type LanePositionValue,
} from "@/services/statisticsApi";

const lanePositions = [
  { name: "탑", value: "top", icon: "/positions/top.svg" },
  { name: "정글", value: "jug", icon: "/positions/jungle.svg" },
  { name: "미드", value: "mid", icon: "/positions/mid.svg" },
  { name: "원딜", value: "adc", icon: "/positions/bottom.svg" },
  { name: "서폿", value: "sup", icon: "/positions/support.svg" },
] as const;

const positions = [{ name: "전체", value: "all" }, ...lanePositions] as const;

type PositionValue = (typeof positions)[number]["value"];

const emptyLaneData = createEmptyLaneTierData();
const emptyChampionData: ChampionSummary[] = [];

const hangeul = [
  "ㄱ",
  "ㄴ",
  "ㄷ",
  "ㄹ",
  "ㅁ",
  "ㅂ",
  "ㅅ",
  "ㅇ",
  "ㅈ",
  "ㅊ",
  "ㅋ",
  "ㅌ",
  "ㅍ",
  "ㅎ",
];

// 한글 초성 추출 함수
const getChosung = (text: string): string => {
  const chosungList = [
    "ㄱ",
    "ㄲ",
    "ㄴ",
    "ㄷ",
    "ㄸ",
    "ㄹ",
    "ㅁ",
    "ㅂ",
    "ㅃ",
    "ㅅ",
    "ㅆ",
    "ㅇ",
    "ㅈ",
    "ㅉ",
    "ㅊ",
    "ㅋ",
    "ㅌ",
    "ㅍ",
    "ㅎ",
  ];

  const result = [];
  for (let i = 0; i < text.length; i++) {
    const char = text.charAt(i);
    const code = char.charCodeAt(0) - 44032;

    if (code >= 0 && code <= 11171) {
      const chosungIndex = Math.floor(code / 588);
      result.push(chosungList[chosungIndex]);
    } else {
      result.push(char);
    }
  }

  return result.join("");
};

const getChampionImageUrl = (
  champion: Pick<
    ChampionSummary,
    "championId" | "championImageFull" | "championNameEn" | "version"
  >
) => getChampionIconUrl(champion);

const getTierLabel = (tier: number | null) => {
  if (tier === null) return "티어 미산정";
  if (tier <= 1) return "OP";
  return `${tier - 1}티어`;
};

const getTierBadgeClass = (tier: number | null) => {
  if (tier === null) return "bg-white text-muted ring-1 ring-line";
  if (tier <= 1) return "bg-primary text-white";
  if (tier === 2) return "bg-primary-line text-ink";
  if (tier === 3) return "bg-tint-strong text-primary-strong";
  return "bg-white text-muted ring-1 ring-line";
};

function TierBadge({
  tier,
  corner,
}: {
  tier: number | null;
  corner?: boolean;
}) {
  return (
    <span
      className={`inline-flex shrink-0 items-center justify-center whitespace-nowrap font-bold ${
        corner
          ? "absolute right-0 top-0 h-[18px] min-w-9 rounded-bl-lg px-1.5 text-[11px]"
          : "h-[22px] min-w-11 rounded-md px-2 text-xs"
      } ${getTierBadgeClass(tier)}`}
    >
      {getTierLabel(tier)}
    </span>
  );
}

function WinRate({ value }: { value: number }) {
  return (
    <span
      className={`font-bold tabular-nums ${value >= 50 ? "text-win" : "text-loss"}`}
    >
      {value.toFixed(1)}%
    </span>
  );
}

function SmallSampleToggle({
  count,
  open,
  onToggle,
}: {
  count: number;
  open: boolean;
  onToggle: () => void;
}) {
  return (
    <button
      type="button"
      aria-expanded={open}
      onClick={onToggle}
      className="w-full cursor-pointer border-t border-line bg-subtle px-4 py-3 text-sm font-semibold text-muted transition-colors hover:bg-tint"
    >
      표본 부족(30판 미만) {count}개 {open ? "접기" : "보기"}
    </button>
  );
}

function TierHeading({ tier }: { tier: number | null }) {
  return (
    <h3 className="flex h-7 items-center gap-2 border-t border-line bg-tint px-3.5 text-[13px] font-bold text-ink">
      <span
        className={`h-2.5 w-2.5 rounded-full border border-primary ${getTierBadgeClass(tier)}`}
        aria-hidden="true"
      />
      {getTierLabel(tier)}
    </h3>
  );
}

const ChampionLaneCell = memo(function ChampionLaneCell({
  champion,
  rank,
  onSelect,
}: {
  champion?: ChampionTier;
  rank: number;
  onSelect: (championNameEn: string) => void;
}) {
  if (!champion) {
    return <div className="border-l border-ink/5 bg-subtle first:border-l-0" />;
  }

  return (
    <button
      type="button"
      onClick={() => onSelect(champion.championNameEn)}
      className="group relative flex w-full min-w-0 flex-col items-center gap-1 border-l border-ink/5 px-1 py-2 text-center md:flex-row md:gap-2.5 md:px-2.5 md:pb-3 md:pt-4 md:text-left transition-colors first:border-l-0 hover:bg-tint"
    >
      <span className="hidden md:block">
        <TierBadge tier={champion.tier} corner />
      </span>
      <span className="hidden w-5 shrink-0 text-center text-[15px] font-semibold tabular-nums text-faint md:block">
        {champion.tier === null ? "-" : rank}
      </span>
      <Image
        src={getChampionImageUrl(champion)}
        alt=""
        width={48}
        height={48}
        className="h-11 w-11 shrink-0 rounded-xl object-cover ring-1 ring-ink/10 transition-transform md:h-12 md:w-12 group-hover:scale-105"
      />
      <span className="w-full min-w-0 md:w-auto md:pt-1.5">
        <span className="block truncate text-xs font-bold leading-4 text-ink md:text-base md:leading-6">
          {champion.championName}
        </span>
        <span className="block text-xs leading-4 md:text-[15px] md:leading-5">
          <WinRate value={Number(champion.winRate)} />
          {champion.games != null && (
            <span className="block text-[11px] tabular-nums text-muted md:text-xs md:leading-4">
              {champion.games.toLocaleString()}판
            </span>
          )}
        </span>
      </span>
    </button>
  );
});

export function ChampionsView() {
  const [selectedPosition, setSelectedPosition] =
    useState<PositionValue>("all");
  const router = useRouter();
  const [selectedHangeul, setSelectedHangeul] = useState("");
  const [searchQuery, setSearchQuery] = useState("");
  const [showSmallSamples, setShowSmallSamples] = useState(false);

  const allPositionQuery = useQuery(allLaneTiersQuery);
  const allChampionQuery = useQuery(allChampionsQuery);

  const allPositionData = allPositionQuery.data ?? emptyLaneData;
  const cachedLaneData =
    selectedPosition === "all" ? [] : allPositionData[selectedPosition];

  const laneTierQuery = useQuery({
    queryKey: ["championTiers", selectedPosition],
    queryFn: () =>
      statisticsApi.getChampionTier(selectedPosition as LanePositionValue),
    enabled: selectedPosition !== "all" && cachedLaneData.length === 0,
    staleTime: 1000 * 60 * 5,
  });

  const data =
    selectedPosition === "all"
      ? []
      : cachedLaneData.length > 0
        ? cachedLaneData
        : (laneTierQuery.data ?? []);
  const allChampionData = allChampionQuery.data ?? emptyChampionData;
  const loading =
    selectedPosition === "all"
      ? allPositionQuery.isLoading
      : cachedLaneData.length === 0 && laneTierQuery.isLoading;

  const tierError =
    selectedPosition === "all"
      ? allPositionQuery.isError
      : cachedLaneData.length === 0 && laneTierQuery.isError;

  const navigateToChampion = useCallback(
    (championNameEn: string) => {
      router.push(`/champions/${championNameEn}`);
    },
    [router]
  );

  const handlePositionClick = useCallback((position: PositionValue) => {
    setSelectedPosition(position);
  }, []);

  const handleHangeulClick = useCallback(
    (hangeul: string) => {
      setSelectedHangeul(selectedHangeul === hangeul ? "" : hangeul);
    },
    [selectedHangeul]
  );

  const filteredChampions = useMemo(() => {
    const normalizedSearchQuery = searchQuery.trim().toLowerCase();

    return allChampionData
      .filter((champion: ChampionSummary) => {
        const matchesSearch =
          normalizedSearchQuery === "" ||
          champion.championName.toLowerCase().includes(normalizedSearchQuery) ||
          champion.championNameEn.toLowerCase().includes(normalizedSearchQuery);

        const matchesChosung =
          !selectedHangeul ||
          getChosung(champion.championName).charAt(0) === selectedHangeul;

        return matchesSearch && matchesChosung;
      })
      .sort((a, b) => a.championName.localeCompare(b.championName, "ko"));
  }, [allChampionData, searchQuery, selectedHangeul]);

  const selectedPositionName =
    positions.find((position) => position.value === selectedPosition)?.name ??
    "전체";

  // 라인마다 티어별 인원이 달라서, 같은 티어끼리 같은 구간에 모은다
  const tierSections = useMemo(() => {
    const lanes = lanePositions.map(
      (position) => allPositionData[position.value] ?? []
    );
    const tiers = [
      ...new Set(lanes.flat().map((champion) => champion.tier)),
    ].sort((a, b) => (a ?? Infinity) - (b ?? Infinity));

    return tiers.map((tier) => {
      const columns = lanes.map((lane) =>
        lane
          .map((champion, index) => ({ champion, rank: index + 1 }))
          .filter(({ champion }) => champion.tier === tier)
      );

      return {
        tier,
        columns,
        rowCount: Math.max(...columns.map((column) => column.length)),
      };
    });
  }, [allPositionData]);

  // 라인마다 그 라인의 판수 합은 경기 수의 두 배다 (양 팀 한 명씩)
  const totalMatches = Math.round(
    Math.max(
      ...lanePositions.map((position) =>
        allPositionData[position.value].reduce(
          (sum, champion) => sum + (champion.games ?? 0),
          0
        )
      )
    ) / 2
  );
  const smallSampleCount = (
    selectedPosition === "all" ? Object.values(allPositionData).flat() : data
  ).filter((champion) => champion.tier === null).length;
  const smallSampleToggle = smallSampleCount > 0 && (
    <SmallSampleToggle
      count={smallSampleCount}
      open={showSmallSamples}
      onToggle={() => setShowSmallSamples((open) => !open)}
    />
  );
  const visibleSections = tierSections.filter(
    ({ tier }) => tier !== null || showSmallSamples
  );
  const visibleData = data.filter(
    ({ tier }) => tier !== null || showSmallSamples
  );

  return (
    <main className="min-h-screen bg-canvas px-4 py-6 text-ink">
      <div className="mx-auto flex w-full max-w-[90rem] flex-col gap-4">
        <section>
          <div className="flex flex-col gap-5 lg:flex-row lg:items-end lg:justify-between">
            <div>
              <h1 className="text-3xl font-bold tracking-tight lg:text-4xl">
                챔피언 분석
              </h1>
              <p className="mt-2 max-w-2xl break-keep text-sm leading-6 text-muted lg:text-base">
                라인별 티어와 챔피언 정보를 빠르게 훑어보고 상세 분석으로
                이동합니다.
              </p>
            </div>
          </div>
        </section>

        <section className="grid items-start gap-4 xl:grid-cols-[17rem_minmax(0,1fr)]">
          <aside className="rounded-xl border border-line bg-white p-4">
            <div className="flex h-12 items-center rounded-lg border border-line bg-subtle px-3">
              <Search className="mr-2 h-4 w-4 text-primary" />
              <input
                className="min-w-0 flex-1 bg-transparent text-sm font-medium text-ink outline-none placeholder:text-faint"
                placeholder="챔피언 검색"
                aria-label="챔피언 검색"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
              />
            </div>

            <ul className="mt-3 flex flex-wrap gap-1.5 rounded-lg bg-subtle p-2">
              {hangeul.map((hangeul) => (
                <li key={hangeul}>
                  <button
                    type="button"
                    aria-pressed={selectedHangeul === hangeul}
                    className={`cursor-pointer rounded-md px-2.5 py-1 text-sm font-semibold transition-colors ${
                      selectedHangeul === hangeul
                        ? "bg-primary text-white"
                        : "text-muted hover:bg-tint-strong hover:text-primary-strong"
                    }`}
                    onClick={() => handleHangeulClick(hangeul)}
                  >
                    {hangeul}
                  </button>
                </li>
              ))}
            </ul>

            <div className="mt-3 max-h-60 overflow-y-auto xl:max-h-[34rem] rounded-xl bg-subtle p-2 ring-1 ring-line">
              {filteredChampions.map((champion: ChampionSummary) => (
                <Link
                  key={champion.championName}
                  href={`/champions/${champion.championNameEn}`}
                  prefetch={false}
                  className="group flex items-center gap-3 rounded-lg px-3 py-2.5 text-ink transition-colors hover:bg-tint-strong"
                >
                  <Image
                    src={getChampionImageUrl(champion)}
                    alt={champion.championName}
                    width={42}
                    height={42}
                    className="h-10 w-10 rounded-lg object-cover transition-transform group-hover:scale-105"
                  />
                  <div className="min-w-0">
                    <div className="truncate text-[15px] font-semibold">
                      {champion.championName}
                    </div>
                    <div className="truncate text-[13px] text-muted">
                      {champion.championNameEn}
                    </div>
                  </div>
                </Link>
              ))}
              {allChampionQuery.isError ? (
                <LoadError
                  message="챔피언 목록을 불러오지 못했습니다."
                  onRetry={() => void allChampionQuery.refetch()}
                />
              ) : (
                filteredChampions.length === 0 && (
                  <div className="px-4 py-10 text-center text-sm font-medium text-muted">
                    검색 결과가 없습니다.
                  </div>
                )
              )}
            </div>
          </aside>

          <div className="min-w-0 rounded-xl border border-line bg-white p-2.5 md:p-4">
            <div className="mb-4 flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
              <div>
                <h2 className="text-2xl font-bold">챔피언 티어리스트</h2>
                <p className="mt-1 text-sm font-medium text-muted">
                  {selectedPosition === "all"
                    ? "이름 아래 숫자는 승률"
                    : `${selectedPositionName} 포지션 기준`}{" "}
                  · 마스터+ 중심 · KR
                  {totalMatches > 0 &&
                    ` · ${totalMatches.toLocaleString()}경기`}{" "}
                  · {DDRAGON_VERSION}
                </p>
              </div>
              <ul className="flex flex-wrap gap-2 rounded-xl bg-tint p-1 ring-1 ring-line">
                {positions.map((position) => (
                  <li key={position.value}>
                    <button
                      type="button"
                      aria-pressed={selectedPosition === position.value}
                      className={`cursor-pointer rounded-lg px-4 py-2 text-sm font-semibold transition-colors ${
                        selectedPosition === position.value
                          ? "bg-primary text-white"
                          : "text-muted hover:bg-tint-strong"
                      }`}
                      onClick={() => handlePositionClick(position.value)}
                    >
                      {position.name}
                    </button>
                  </li>
                ))}
              </ul>
            </div>

            <div className="overflow-x-auto overflow-y-hidden rounded-xl bg-white ring-1 ring-line">
              {loading ? (
                <div className="px-4 py-16 text-center text-sm font-medium text-muted">
                  <Loader2 className="mx-auto h-8 w-8 animate-spin text-primary" />
                  <p className="mt-3">챔피언 데이터를 불러오는 중입니다.</p>
                </div>
              ) : tierError ? (
                <LoadError
                  message="챔피언 티어를 불러오지 못했습니다."
                  onRetry={() =>
                    void (
                      selectedPosition === "all"
                        ? allPositionQuery
                        : laneTierQuery
                    ).refetch()
                  }
                />
              ) : selectedPosition === "all" ? (
                <>
                  <div className="md:min-w-[56rem]">
                    <div className="grid grid-cols-5 bg-white text-sm font-bold text-ink md:text-base">
                      {lanePositions.map((position) => (
                        <div
                          key={position.value}
                          className="flex items-center justify-center gap-1 border-l border-ink/5 py-3 md:gap-2 first:border-l-0"
                        >
                          <Image
                            src={position.icon}
                            alt=""
                            width={20}
                            height={20}
                          />
                          {position.name}
                        </div>
                      ))}
                    </div>

                    {visibleSections.map((section) => (
                      <section key={section.tier ?? "unranked"}>
                        <TierHeading tier={section.tier} />
                        {Array.from({ length: section.rowCount }).map(
                          (_, rowIndex) => (
                            <div
                              key={rowIndex}
                              className="grid grid-cols-5 border-t border-ink/5 [contain-intrinsic-size:auto_5rem] [content-visibility:auto]"
                            >
                              {section.columns.map((column, laneIndex) => (
                                <ChampionLaneCell
                                  key={lanePositions[laneIndex].value}
                                  champion={column[rowIndex]?.champion}
                                  rank={column[rowIndex]?.rank ?? 0}
                                  onSelect={navigateToChampion}
                                />
                              ))}
                            </div>
                          )
                        )}
                      </section>
                    ))}

                    {smallSampleToggle}

                    {tierSections.length === 0 && (
                      <div className="px-4 py-16 text-center text-sm font-medium text-muted">
                        표시할 챔피언 데이터가 없습니다.
                      </div>
                    )}
                  </div>
                </>
              ) : (
                <>
                  <div className="hidden grid-cols-[4rem_minmax(12rem,1fr)_6rem_5rem_6rem_5rem_5rem] gap-3 bg-white px-4 py-3 text-[15px] font-bold text-ink md:grid">
                    <div className="text-left">순위</div>
                    <div className="text-left">챔피언</div>
                    <div className="text-left">티어</div>
                    <div className="text-left">점수</div>
                    <div className="text-left">승률</div>
                    <div className="text-left">점수차</div>
                    <div className="text-left">판수</div>
                  </div>
                  {visibleData.map((item: ChampionTier, index: number) => (
                    <Fragment key={item.championName}>
                      {item.tier !== visibleData[index - 1]?.tier && (
                        <TierHeading tier={item.tier} />
                      )}
                      <Link
                        href={`/champions/${item.championNameEn}`}
                        prefetch={false}
                        className="grid grid-cols-[3rem_minmax(0,1fr)_auto] items-center gap-3 border-t border-ink/5 px-4 py-2.5 text-base text-ink transition-colors hover:bg-tint md:grid-cols-[4rem_minmax(12rem,1fr)_6rem_5rem_6rem_5rem_5rem]"
                      >
                        <div className="text-left text-lg font-bold tabular-nums">
                          {item.tier === null ? "-" : index + 1}
                        </div>
                        <div className="flex min-w-0 items-center gap-3">
                          <Image
                            src={getChampionImageUrl(item)}
                            alt={item.championName}
                            width={48}
                            height={48}
                            className="h-12 w-12 rounded-xl object-cover ring-1 ring-ink/10"
                          />
                          <div className="min-w-0">
                            <div className="truncate text-base font-bold">
                              {item.championName}
                            </div>
                            <div className="hidden truncate text-[13px] text-muted md:block">
                              {item.championNameEn}
                            </div>
                            <div className="text-[13px] text-muted md:hidden">
                              승률 <WinRate value={Number(item.winRate)} />
                              {item.games != null &&
                                ` · ${item.games.toLocaleString()}판`}
                            </div>
                          </div>
                        </div>
                        <div className="justify-self-end md:justify-self-start">
                          <TierBadge tier={item.tier} />
                        </div>
                        <div className="hidden font-bold md:block">
                          {item.score}
                        </div>
                        <div className="hidden font-bold md:block">
                          <WinRate value={Number(item.winRate)} />
                        </div>
                        <div
                          className={`hidden font-bold md:block ${
                            item.scoreDiff >= 0 ? "text-win" : "text-loss"
                          }`}
                        >
                          {item.scoreDiff >= 0 ? "+" : ""}
                          {item.scoreDiff}
                        </div>
                        <div className="hidden tabular-nums text-muted md:block">
                          {item.games?.toLocaleString() ?? "-"}
                        </div>
                      </Link>
                    </Fragment>
                  ))}
                  {smallSampleToggle}
                  {data.length === 0 && (
                    <div className="px-4 py-16 text-center text-sm font-medium text-muted">
                      표시할 챔피언 데이터가 없습니다.
                    </div>
                  )}
                </>
              )}
            </div>
          </div>
        </section>
      </div>
    </main>
  );
}
