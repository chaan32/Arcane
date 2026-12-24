interface ChampionStatsProps {
  tier?: number | string | null;
  winRate?: number;
  pickRate?: number;
  gameCount?: number;
}

export function ChampionStats({
  tier,
  winRate,
  pickRate,
  gameCount,
}: ChampionStatsProps) {
  const tierLabel = (() => {
    if (tier == null || tier === "") return gameCount ? "티어 미산정" : "-";
    if (tier === 1 || tier === "1") return "OP";
    if (tier === 2 || tier === "2") return "1티어";
    if (tier === 3 || tier === "3") return "2티어";
    if (tier === 4 || tier === "4") return "3티어";
    if (tier === 5 || tier === "5") return "4티어";
    return String(tier);
  })();

  const stats = [
    { label: "티어", value: tierLabel },
    {
      label: "승률",
      value: winRate == null ? "-" : `${Number(winRate).toFixed(2)}%`,
    },
    {
      label: "픽률",
      value: pickRate == null ? "-" : `${Number(pickRate).toFixed(2)}%`,
    },
    {
      label: "게임수",
      value: gameCount == null ? "-" : gameCount.toLocaleString(),
    },
  ];

  return (
    <dl className="flex flex-wrap gap-x-10 gap-y-4">
      {stats.map((stat) => (
        <div key={stat.label}>
          <dt className="text-sm text-white/70">{stat.label}</dt>
          <dd className="mt-1 text-2xl font-bold leading-none tabular-nums text-white">
            {stat.value}
          </dd>
        </div>
      ))}
    </dl>
  );
}
