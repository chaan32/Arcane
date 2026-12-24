"use client";

import React, { useEffect, useState } from "react";
import Image from "next/image";
import { useChampionDetail } from "@/hooks/useChampionDetail";
import { LaneSelector } from "./_components/LaneSelector";
import { ChampionDetailHeader } from "./_components/ChampionDetailHeader";
import { ChampionBuildTab } from "./_components/ChampionBuildTab";
import { ChampionBaseStats } from "./_components/ChampionBaseStats";
import { ChampionPatchNotes } from "./_components/ChampionPatchNotes";
import { ChampionMatchups } from "./_components/ChampionMatchups";

export default function ChampionPage({
  params,
}: {
  params: Promise<{ name: string }>;
}) {
  const resolvedParams = React.use(params);
  const decodedName = decodeURIComponent(resolvedParams.name);
  const [laneIndex, setLaneIndex] = useState<number>(0);
  const [activeTab, setActiveTab] = useState("빌드");

  // 챔피언 데이터 가져오기
  const { data, skill, isLoading, error } = useChampionDetail(decodedName);
  const hasAnalysisData = data.length > 0;
  const championPatchName =
    skill?.nameKo || data[laneIndex]?.detailChampInfo.championName || decodedName;

  useEffect(() => {
    if (laneIndex >= data.length) {
      setLaneIndex(0);
    }
  }, [data.length, laneIndex]);

  const splashUrl = skill?.imageFull
    ? `https://ddragon.leagueoflegends.com/cdn/img/champion/splash/${skill.imageFull.replace(".png", "_0.jpg")}`
    : null;

  // 하단 탭 관리
  const tabs = [
    { id: "빌드", label: "빌드" },
    { id: "정보", label: "기본 정보" },
    { id: "패치", label: "패치 정보" },
  ];

  // ========= 데탑 먼저 진행  =========
  return (
    <main className="flex flex-col text-ink lg:min-h-[calc(100vh-4rem)]">
      {/* 상단 챔피언 요약 세션*/}
      <section className="relative isolate w-full overflow-x-clip bg-pine text-white">
        {splashUrl && (
          <Image
            src={splashUrl}
            alt=""
            fill
            sizes="(min-width: 1024px) 60vw, 100vw"
            className="-z-10 object-cover object-[center_20%] opacity-60 mask-l-from-20% lg:left-auto! lg:w-3/5!"
          />
        )}
        <div className="mx-auto flex max-w-[84rem] flex-col gap-6 px-4 py-8 lg:py-10">
          {/* 라인 선택 탭 */}
          {hasAnalysisData && (
            <LaneSelector
              data={data}
              laneIndex={laneIndex}
              onLaneChange={setLaneIndex}
            />
          )}

          {/* 챔피언 상세 정보*/}
          <ChampionDetailHeader
            data={data}
            laneIndex={laneIndex}
            skill={skill}
            championDisplayName={decodedName}
          />
        </div>
      </section>

      {/* 2. 중간 콘텐츠 영역 */}
      <div className="mx-auto w-full max-w-[84rem] px-4 pt-6">
        <nav className="flex gap-5 border-b border-line">
          {tabs.map((tab) => (
            <button
              key={tab.id}
              onClick={() => setActiveTab(tab.id)}
              className={`-mb-px cursor-pointer border-b-2 py-2.5 text-base font-semibold transition-colors ${
                activeTab === tab.id
                  ? "border-primary text-ink"
                  : "border-transparent text-muted hover:text-ink"
              }`}
            >
              {tab.label}
            </button>
          ))}
        </nav>

        {/* 탭 내용 영역  */}
        <div className="mt-4 mb-6 overflow-x-auto rounded-xl border border-line bg-white px-4 lg:px-5">
          {/* 챔피언 빌드 영역 */}
          {activeTab === "빌드" && (
            <ChampionBuildTab
              data={data}
              laneIndex={laneIndex}
              isLoading={isLoading}
              errorMessage={error?.message}
            />
          )}

          {/* 기본 정보 영역 */}
          {activeTab === "정보" && <ChampionBaseStats stats={skill?.stats} />}

          {/* 패치 정보 영역 */}
          {activeTab === "패치" && (
            <ChampionPatchNotes championName={championPatchName} />
          )}
        </div>
      </div>

      {/* 3. 하단 영역 */}
      {/* 챔피언 매치업 정보 */}
      <ChampionMatchups
        data={data}
        laneIndex={laneIndex}
        isLoading={isLoading}
      />
    </main>
  );
}
