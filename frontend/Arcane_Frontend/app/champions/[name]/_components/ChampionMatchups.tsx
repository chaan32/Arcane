import Image from "next/image";
import type { ChampionDetailDto } from "@/types/championDetail";

interface ChampionMatchupsProps {
  data: ChampionDetailDto[];
  laneIndex: number;
  isLoading?: boolean;
}

const matchupCards = [
  {
    key: "hard",
    title: "상대하기 어려운 챔피언",
    message: "까다로운 상대 분석을 준비하고 있어요.",
  },
  {
    key: "easy",
    title: "상대하기 쉬운 챔피언",
    message: "편하게 상대할 수 있는 픽을 정리 중이에요.",
  },
  {
    key: "synergy",
    title: "함께하기 좋은 챔피언",
    message: "잘 맞는 조합 데이터를 모으고 있어요.",
  },
];

export function ChampionMatchups({
  data,
  laneIndex,
  isLoading,
}: ChampionMatchupsProps) {
  if (isLoading) {
    return (
      <section className="mx-auto w-full max-w-[84rem] px-4 pb-16">
        <div className="flex min-h-[16rem] items-center justify-center rounded-lg border border-line bg-white text-d-body3-r text-muted">
          매치업 데이터를 불러오는 중입니다.
        </div>
      </section>
    );
  }

  if (!data[laneIndex]) {
    return (
      <section className="mx-auto w-full max-w-[84rem] px-4 pb-16">
        <div className="flex min-h-[16rem] flex-col items-center justify-center gap-[0.5rem] rounded-lg border border-line bg-white text-center">
          <p className="text-d-body2 text-ink">매치업 분석 데이터가 없습니다.</p>
          <p className="text-d-body3-r text-muted">
            수집된 매치 분석이 완료되면 상대 챔피언별 승률이 표시됩니다.
          </p>
        </div>
      </section>
    );
  }

  return (
    <section className="mx-auto w-full max-w-[84rem] px-4 pb-16">
      <div className="grid gap-4 md:grid-cols-3">
        {matchupCards.map((card) => (
          <div
            key={card.key}
            className="flex min-h-[18rem] flex-col items-center justify-center rounded-lg border border-line bg-white px-[1.5rem] py-[2rem] text-center"
          >
            <Image
              src="/service-soon-matchup.svg"
              alt="서비스 예정"
              width={210}
              height={154}
              className="mb-[1.25rem] h-auto w-[13rem]"
            />
            <h3 className="text-d-body2 text-ink">{card.title}</h3>
            <p className="mt-[0.65rem] text-d-body3-r text-muted">
              {card.message}
            </p>
            <span className="mt-[1.25rem] rounded-md bg-tint px-[1rem] py-[0.4rem] text-[0.85rem] font-semibold text-primary">
              서비스 예정
            </span>
          </div>
        ))}
      </div>
    </section>
  );
}
