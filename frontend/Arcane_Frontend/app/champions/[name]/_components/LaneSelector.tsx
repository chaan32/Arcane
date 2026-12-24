interface LaneData {
  detailChampBuild?: { lane?: string };
  detailChampInfo?: { winRate?: number; percent?: number; gameCount?: number };
}

interface LaneSelectorProps {
  data: LaneData[];
  laneIndex: number;
  onLaneChange: (index: number) => void;
}

export function LaneSelector({
  data,
  laneIndex,
  onLaneChange,
}: LaneSelectorProps) {
  return (
    <div className="flex flex-wrap gap-2">
      {data.map((laneData, idx) => (
        <button
          type="button"
          key={laneData.detailChampBuild?.lane ?? idx}
          onClick={() => onLaneChange(idx)}
          aria-pressed={laneIndex === idx}
          className={`min-w-[7.5rem] cursor-pointer rounded-lg border px-4 py-2.5 text-left transition-colors ${
            laneIndex === idx
              ? "border-mint bg-mint text-pine"
              : "border-pine-line bg-pine/80 text-white hover:border-mint"
          }`}
        >
          <span className="block text-[0.8rem] font-semibold uppercase tracking-[0.04em]">
            {laneData.detailChampBuild?.lane ?? "-"}
          </span>
          <span className="mt-[0.25rem] block text-xl font-bold leading-none">
            {Number(laneData.detailChampInfo?.percent ?? 0).toFixed(1)}%
          </span>
          <span
            className={`mt-[0.3rem] block text-[0.78rem] font-medium ${
              laneIndex === idx ? "text-pine/80" : "text-white/70"
            }`}
          >
            승률 {Number(laneData.detailChampInfo?.winRate ?? 0).toFixed(1)}%
          </span>
        </button>
      ))}
    </div>
  );
}
