"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import Image from "next/image";
import Link from "next/link";
import LoadError from "@/components/common/LoadError";
import {
  getTierBadgeClassName,
  getTierShortLabel,
} from "@/app/summoner/[name]/_lib/summonerFormatters";
import { getSummonerUrl } from "@/utils/navigation";
import {
  emptyRanking,
  rankingQueryOptions,
  type RankingTier,
} from "@/services/rankingApi";
import { getDataDragonProfileIconUrl } from "@/services/dataDragonApi";

// 티어 옵션 정의
const TIER_OPTIONS: readonly {
  value: RankingTier;
  label: string;
  color: string;
}[] = [
  { value: "all", label: "전체 티어", color: "#64766f" },
  { value: "challenger", label: "챌린저", color: "#b7791f" },
  { value: "grandmaster", label: "그랜드마스터", color: "#d64b66" },
  { value: "master", label: "마스터", color: "#8b5cf6" },
] as const;

type TierValue = RankingTier;

// 티어 아이콘 컴포넌트
function TierIcon({ tier }: { tier: TierValue }) {
  const tierData = TIER_OPTIONS.find((t) => t.value === tier);
  const color = tierData?.color || "#64766f";

  return (
    <svg
      width="24"
      height="24"
      viewBox="0 0 24 24"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
    >
      {/* 날개 모양 아이콘 */}
      <path
        d="M12 2L8 6L4 4L6 10L2 14L8 14L12 22L16 14L22 14L18 10L20 4L16 6L12 2Z"
        fill={color}
        stroke={color}
        strokeWidth="1"
        strokeLinejoin="round"
      />
      {/* 중앙 원 */}
      <circle cx="12" cy="12" r="3" fill="#ffffff" />
    </svg>
  );
}

export function RankingView() {
  const [currentPage, setCurrentPage] = useState(1);
  const [selectedTier, setSelectedTier] = useState<TierValue>("all");
  const [isDropdownOpen, setIsDropdownOpen] = useState(false);
  const dropdownRef = useRef<HTMLDivElement>(null);

  const rankingQuery = useQuery({
    ...rankingQueryOptions(selectedTier, currentPage),
    placeholderData: (previousData) => previousData,
  });

  const rankings = rankingQuery.data ?? emptyRanking;
  const isLoading = rankingQuery.isLoading;

  // 드롭다운 외부 클릭 시 닫기
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (
        dropdownRef.current &&
        !dropdownRef.current.contains(event.target as Node)
      ) {
        setIsDropdownOpen(false);
      }
    };
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setIsDropdownOpen(false);
    };
    document.addEventListener("mousedown", handleClickOutside);
    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("mousedown", handleClickOutside);
      document.removeEventListener("keydown", handleKeyDown);
    };
  }, []);

  // 티어 변경 시 페이지 리셋
  const handleTierChange = useCallback((tier: TierValue) => {
    setSelectedTier(tier);
    setCurrentPage(1);
    setIsDropdownOpen(false);
  }, []);

  // 페이지 이동 함수
  const goToPage = useCallback(
    (page: number) => {
      if (page >= 1 && page <= rankings.totalPage) {
        setCurrentPage(page);
        window.scrollTo(0, 0);
      }
    },
    [rankings.totalPage]
  );

  // 페이지 버튼 렌더링 (10페이지씩 그룹)
  const pageButtons = useMemo(() => {
    const buttons = [];
    const pageGroup = Math.floor((currentPage - 1) / 10); // 현재 페이지가 속한 그룹 (0, 1, 2...)
    const startPage = pageGroup * 10 + 1; // 그룹의 시작 페이지
    const endPage = Math.min(startPage + 9, rankings.totalPage); // 그룹의 끝 페이지

    for (let i = startPage; i <= endPage; i++) {
      buttons.push(
        <button
          key={i}
          aria-label={`${i}페이지`}
          aria-current={currentPage === i ? "page" : undefined}
          onClick={() => goToPage(i)}
          className={`w-8 h-8 rounded border flex items-center justify-center text-sm transition-colors ${
            currentPage === i
              ? "border-primary-line text-white bg-primary"
              : "border-line text-muted bg-white hover:bg-tint-strong hover:text-primary-strong"
          }`}
        >
          {i}
        </button>
      );
    }
    return buttons;
  }, [currentPage, goToPage, rankings.totalPage]);

  return (
    <div className="min-h-screen text-ink">
      <div className="max-w-6xl mx-auto py-8 px-4">
        <div className="flex items-center justify-between mb-6">
          <h1 className="text-3xl font-bold tracking-tight lg:text-4xl">
            랭킹
          </h1>

          {/* 티어 드롭다운 */}
          <div className="relative" ref={dropdownRef}>
            <button
              type="button"
              aria-expanded={isDropdownOpen}
              onClick={() => setIsDropdownOpen(!isDropdownOpen)}
              className="flex min-w-[180px] items-center gap-2 rounded-lg border border-line bg-white px-4 py-2 transition-colors hover:border-primary-line"
            >
              {/* 티어 아이콘 */}
              <TierIcon tier={selectedTier} />
              <span className="font-medium">
                {TIER_OPTIONS.find((t) => t.value === selectedTier)?.label}
              </span>
              <svg
                className={`w-4 h-4 ml-auto transition-transform ${
                  isDropdownOpen ? "rotate-180" : ""
                }`}
                fill="none"
                stroke="currentColor"
                viewBox="0 0 24 24"
              >
                <path
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  strokeWidth={2}
                  d="M19 9l-7 7-7-7"
                />
              </svg>
            </button>

            {/* 드롭다운 메뉴 */}
            {isDropdownOpen && (
              <div className="absolute right-0 z-50 mt-2 w-full overflow-hidden rounded-lg border border-line bg-white shadow-pop">
                {TIER_OPTIONS.map((tier) => (
                  <button
                    key={tier.value}
                    type="button"
                    aria-pressed={selectedTier === tier.value}
                    onClick={() => handleTierChange(tier.value)}
                    className={`flex w-full items-center gap-3 px-4 py-3 transition-colors hover:bg-tint-strong ${
                      selectedTier === tier.value ? "bg-tint" : ""
                    }`}
                  >
                    <TierIcon tier={tier.value} />
                    <span className="font-medium">{tier.label}</span>
                  </button>
                ))}
              </div>
            )}
          </div>
        </div>

        <div>
          <div>
            {/* 테이블 헤더 */}
            <div className="overflow-hidden rounded-t-xl border border-b-0 border-line bg-white">
              <div className="hidden grid-cols-12 gap-4 border-b border-line bg-tint px-4 py-3 text-sm text-muted md:grid">
                <div className="col-span-1 text-center">순위</div>
                <div className="col-span-3">소환사명</div>
                <div className="col-span-2 text-center">티어</div>
                <div className="col-span-1 text-center">레벨</div>
                <div className="col-span-5 text-center">승률</div>
              </div>
            </div>

            {/* 테이블 바디 */}
            <div className="min-h-[600px] divide-y divide-line rounded-b-xl border border-t-0 border-line bg-white">
              {isLoading ? (
                <div className="py-12 text-center text-muted">
                  랭킹 데이터를 불러오는 중...
                </div>
              ) : rankingQuery.isError ? (
                <LoadError
                  message="랭킹을 불러오지 못했습니다."
                  onRetry={() => void rankingQuery.refetch()}
                />
              ) : rankings.rankers.length === 0 ? (
                <div className="px-4 py-16 text-center">
                  <p className="font-semibold text-ink">
                    아직 랭킹 데이터가 없습니다.
                  </p>
                  <p className="mt-1 text-sm text-muted">
                    랭킹이 집계되면 여기에 표시됩니다.
                  </p>
                </div>
              ) : (
                rankings.rankers.map((player, index) => {
                  const totalGames = player.wins + player.losses;
                  const winPercentage =
                    totalGames > 0 ? (player.wins / totalGames) * 100 : 0;
                  // 실제 순위 계산 (페이지 * 100 + index + 1)
                  const actualRank = (currentPage - 1) * 100 + index + 1;

                  return (
                    <div
                      key={player.puuid}
                      className="grid grid-cols-[2.25rem_minmax(0,1fr)_auto] items-center gap-x-3 gap-y-2 px-3 py-3 transition-colors hover:bg-tint-strong md:grid-cols-12 md:gap-4 md:px-4"
                    >
                      {/* 순위 */}
                      <div className="row-span-2 text-center text-lg font-medium md:row-span-1">
                        {actualRank}
                      </div>

                      {/* 소환사명 */}
                      <Link
                        href={getSummonerUrl(
                          `${player.gameName}#${player.tagLine}`
                        )}
                        prefetch={false}
                        className="flex min-w-0 items-center gap-3 transition-colors md:col-span-3 hover:text-primary-strong"
                      >
                        {/* 프로필 아이콘 */}
                        <Image
                          src={getDataDragonProfileIconUrl(
                            player.profileIconId
                          )}
                          alt=""
                          width={40}
                          height={40}
                          className="h-10 w-10 shrink-0 rounded-full"
                        />
                        <div className="min-w-0 [overflow-wrap:anywhere]">
                          <span className="font-medium">{player.gameName}</span>
                          <span className="text-muted">#{player.tagLine}</span>
                        </div>
                      </Link>

                      {/* 티어 */}
                      <div className="flex items-center justify-center gap-1 md:col-span-2">
                        <span className={getTierBadgeClassName(player.rank)}>
                          {getTierShortLabel(player.rank)}
                        </span>
                        <span className="text-ink">
                          {player.leaguePoints.toLocaleString("ko-KR")}
                        </span>
                        <span className="text-sm text-muted">LP</span>
                      </div>

                      {/* 레벨 */}
                      <div className="hidden text-center text-muted md:block">
                        {player.summonerLevel}
                      </div>

                      {/* 승률 */}
                      <div className="col-span-2 flex items-center gap-3 md:col-span-5">
                        <span className="text-sm text-muted md:hidden">
                          Lv.{player.summonerLevel}
                        </span>
                        {/* 승/패 바 */}
                        <div className="flex-1 flex h-5 rounded overflow-hidden text-xs font-medium">
                          <div
                            className="flex min-w-[40px] items-center justify-center bg-win text-white"
                            style={{ width: `${winPercentage}%` }}
                          >
                            {player.wins}
                          </div>
                          <div
                            className="flex min-w-[40px] items-center justify-center bg-loss text-white"
                            style={{ width: `${100 - winPercentage}%` }}
                          >
                            {player.losses}
                          </div>
                        </div>
                        {/* 승률 퍼센트 */}
                        <div className="w-14 text-right md:w-16">
                          <span className="font-medium text-primary">
                            {player.winRate.toFixed(1)}
                          </span>
                          <span className="text-muted">%</span>
                        </div>
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          </div>
        </div>

        {/* 페이지네이션 */}
        {rankings.totalPage > 0 && (
          <nav
            aria-label="랭킹 페이지"
            className="mt-6 flex flex-wrap items-center justify-center gap-1"
          >
            {/* 맨 처음 */}
            <button
              type="button"
              aria-label="첫 페이지"
              onClick={() => goToPage(1)}
              disabled={currentPage === 1}
              className="flex h-8 w-8 items-center justify-center rounded text-muted transition-colors hover:bg-tint-strong hover:text-primary-strong disabled:cursor-not-allowed disabled:opacity-30"
            >
              «
            </button>
            {/* 이전 10페이지 그룹 */}
            <button
              type="button"
              aria-label="이전 10페이지"
              onClick={() => {
                const pageGroup = Math.floor((currentPage - 1) / 10);
                const prevGroupStart = (pageGroup - 1) * 10 + 1;
                goToPage(Math.max(1, prevGroupStart));
              }}
              disabled={currentPage <= 10}
              className="flex h-8 w-8 items-center justify-center rounded text-muted transition-colors hover:bg-tint-strong hover:text-primary-strong disabled:cursor-not-allowed disabled:opacity-30"
            >
              ‹
            </button>

            {/* 페이지 번호들 */}
            {pageButtons}

            {/* 다음 10페이지 그룹 */}
            <button
              type="button"
              aria-label="다음 10페이지"
              onClick={() => {
                const pageGroup = Math.floor((currentPage - 1) / 10);
                const nextGroupStart = (pageGroup + 1) * 10 + 1;
                goToPage(Math.min(rankings.totalPage, nextGroupStart));
              }}
              disabled={
                Math.floor((currentPage - 1) / 10) >=
                Math.floor((rankings.totalPage - 1) / 10)
              }
              className="flex h-8 w-8 items-center justify-center rounded text-muted transition-colors hover:bg-tint-strong hover:text-primary-strong disabled:cursor-not-allowed disabled:opacity-30"
            >
              ›
            </button>
            {/* 맨 끝 */}
            <button
              type="button"
              aria-label="마지막 페이지"
              onClick={() => goToPage(rankings.totalPage)}
              disabled={currentPage === rankings.totalPage}
              className="flex h-8 w-8 items-center justify-center rounded text-muted transition-colors hover:bg-tint-strong hover:text-primary-strong disabled:cursor-not-allowed disabled:opacity-30"
            >
              »
            </button>
          </nav>
        )}
      </div>
    </div>
  );
}
