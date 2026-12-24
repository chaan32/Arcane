"use client";

import { memo } from "react";

export type MatchFilterKey = "all" | "solo" | "flex" | "normal" | "other";

export const matchFilters: { key: MatchFilterKey; label: string }[] = [
  { key: "all", label: "전체" },
  { key: "solo", label: "솔로랭크" },
  { key: "flex", label: "자유랭크" },
  { key: "normal", label: "일반" },
  { key: "other", label: "나머지" },
];

type MatchFilterTabsProps = {
  activeFilter: MatchFilterKey;
  counts: Record<MatchFilterKey, number>;
  onChange: (filter: MatchFilterKey) => void;
};

type MatchLoadMoreButtonProps = {
  errorMessage: string | null;
  hasMoreMatches: boolean;
  isDisabled: boolean;
  isLoading: boolean;
  onLoadMore: () => void;
};

export const MatchFilterTabs = memo(function MatchFilterTabs({
  activeFilter,
  counts,
  onChange,
}: MatchFilterTabsProps) {
  return (
    <div className="flex flex-wrap items-center gap-1.5">
      {matchFilters.map((filter) => {
        const isActive = activeFilter === filter.key;

        return (
          <button
            key={filter.key}
            onClick={() => onChange(filter.key)}
            className={`rounded-md px-4 py-2 text-sm font-medium transition-colors ${
              isActive
                ? "bg-primary text-white"
                : "border border-line bg-white text-muted hover:bg-tint hover:text-primary"
            }`}
          >
            {filter.label}
            <span className="ml-1 text-xs opacity-75">
              {counts[filter.key]}
            </span>
          </button>
        );
      })}
      <p className="ml-1 text-xs text-muted">
        칼바람 나락은 전적에 표시되지 않습니다.
      </p>
    </div>
  );
});

export const MatchLoadMoreButton = memo(function MatchLoadMoreButton({
  errorMessage,
  hasMoreMatches,
  isDisabled,
  isLoading,
  onLoadMore,
}: MatchLoadMoreButtonProps) {
  return (
    <div className="flex flex-col items-center gap-2 py-3">
      {errorMessage && (
        <p role="alert" className="text-sm font-medium text-loss">
          {errorMessage}
        </p>
      )}
      {hasMoreMatches ? (
        <button
          type="button"
          onClick={onLoadMore}
          disabled={isDisabled}
          className="rounded-md bg-primary px-7 py-3 text-sm font-semibold text-white transition-colors hover:bg-primary-strong disabled:cursor-not-allowed disabled:bg-primary-line"
        >
          {isLoading ? "불러오는 중..." : "전적 더 보기"}
        </button>
      ) : (
        <div className="rounded-md bg-white px-5 py-2 text-sm font-medium text-muted ring-1 ring-line">
          더 불러올 전적이 없습니다
        </div>
      )}
    </div>
  );
});
