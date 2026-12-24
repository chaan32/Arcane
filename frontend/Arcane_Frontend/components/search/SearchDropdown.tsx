"use client";

import { useState } from "react";
import { SummonerDropdownType } from "@/types/summoner";
import { Star } from "../icons/Star";
import { Close } from "../icons/Close";
import {
  getSaveRecentEnabled,
  isFavoriteSummoner,
  removeFavoriteSummoner,
  removeRecentSummoner,
  setSaveRecentEnabled,
  toggleFavoriteSummoner,
} from "@/lib/summonerSearchStorage";
import { ExternalImage } from "@/components/common/ExternalImage";

interface Props {
  favoriteSummoners: SummonerDropdownType[];
  query: string;
  recentSummoners: SummonerDropdownType[];
  results: SummonerDropdownType[];
  onSelect: (summoner: SummonerDropdownType) => void;
}

export default function SearchDropdown({
  favoriteSummoners,
  query,
  recentSummoners,
  results,
  onSelect,
}: Props) {
  const [activeTab, setActiveTab] = useState<"recent" | "favorite">("recent");
  const [saveEnabled, setSaveEnabled] = useState(() => getSaveRecentEnabled());
  const hasQuery = query.trim().length > 0;
  const list = hasQuery
    ? results
    : activeTab === "recent"
      ? recentSummoners
      : favoriteSummoners;

  const toggleSaveRecent = () => {
    const nextValue = !saveEnabled;
    setSaveEnabled(nextValue);
    setSaveRecentEnabled(nextValue);
  };

  const removeSummoner = (summoner: SummonerDropdownType) => {
    if (activeTab === "favorite") {
      removeFavoriteSummoner(summoner);
      return;
    }

    removeRecentSummoner(summoner);
  };

  return (
    <div
      className="absolute left-0 top-[calc(100%+0.6rem)] z-50 w-full min-w-[20rem] overflow-hidden rounded-xl border border-line bg-white text-ink shadow-pop"
      onMouseDown={(e) => e.preventDefault()}
    >
      {!hasQuery && (
        <div className="flex items-center gap-2 border-b border-line bg-subtle p-2">
          {[
            { key: "recent", label: "최근검색" },
            { key: "favorite", label: "즐겨찾기" },
          ].map((tab) => (
            <button
              key={tab.key}
              type="button"
              onClick={() => setActiveTab(tab.key as "recent" | "favorite")}
              className={`h-9 flex-1 rounded-full text-sm font-semibold transition-colors ${
                activeTab === tab.key
                  ? "bg-primary text-white"
                  : "bg-white text-muted hover:bg-tint"
              }`}
            >
              {tab.label}
            </button>
          ))}
        </div>
      )}

      {!hasQuery && activeTab === "recent" && (
        <div className="flex items-center justify-between border-b border-line px-4 py-2 text-xs font-medium text-muted">
          <span>최근 검색 저장</span>
          <button
            type="button"
            onClick={toggleSaveRecent}
            className={`rounded-md px-3 py-1 font-bold ${
              saveEnabled
                ? "bg-primary text-white"
                : "bg-tint text-faint"
            }`}
          >
            {saveEnabled ? "ON" : "OFF"}
          </button>
        </div>
      )}

      <div className="max-h-[22rem] overflow-y-auto p-2">
        {list.length > 0 ? (
          list.map((item) => {
            if (!item) return null;
            const favorite = isFavoriteSummoner(item);

            return (
              <div
                key={item.puuid || item.id}
                role="button"
                tabIndex={0}
                onClick={() => onSelect(item)}
                onKeyDown={(e) => {
                  if (e.key === "Enter" || e.key === " ") {
                    e.preventDefault();
                    onSelect(item);
                  }
                }}
                className="flex w-full items-center justify-between rounded-lg p-2 text-left transition-colors hover:bg-tint"
              >
                <div className="flex min-w-0 items-center gap-3">
                  <div className="h-10 w-10 shrink-0 overflow-hidden rounded-md bg-tint ring-1 ring-line">
                    {item.profileUrl ? (
                      <ExternalImage
                        src={item.profileUrl}
                        alt="icon"
                        width={40}
                        height={40}
                        sizes="40px"
                        className="h-full w-full object-cover"
                        loading="lazy"
                        fallback={<div className="h-full w-full bg-tint" />}
                      />
                    ) : (
                      <div className="h-full w-full bg-tint" />
                    )}
                  </div>

                  <div className="min-w-0">
                    <div className="flex min-w-0 items-center">
                      <span className="truncate text-sm font-semibold text-ink">
                        {item.gameName}
                      </span>
                      <span className="ml-1 shrink-0 text-sm font-semibold text-muted">
                        #{item.tagLine}
                      </span>
                    </div>
                    <span className="text-xs font-medium text-faint">
                      Level {item.level ?? "none"}
                    </span>
                  </div>
                </div>

                <div className="flex shrink-0 items-center gap-1">
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      toggleFavoriteSummoner(item);
                    }}
                    aria-label="즐겨찾기 토글"
                    className={`rounded-full p-1.5 ${
                      favorite ? "text-primary" : "text-faint"
                    } hover:bg-white`}
                  >
                    <Star className="h-4 w-4" />
                  </button>
                  <button
                    type="button"
                    className="rounded-md p-1.5 text-faint hover:bg-white hover:text-primary"
                    onClick={(e) => {
                      e.stopPropagation();
                      removeSummoner(item);
                    }}
                    aria-label="검색 기록 삭제"
                  >
                    <Close className="h-4 w-4" />
                  </button>
                </div>
              </div>
            );
          })
        ) : (
          <div className="py-8 text-center text-sm font-semibold text-muted">
            {hasQuery
              ? "일치하는 소환사 정보가 없습니다."
              : activeTab === "recent"
                ? "최근 검색 내역이 없습니다."
                : "즐겨찾기한 소환사가 없습니다."}
          </div>
        )}
      </div>
    </div>
  );
}
