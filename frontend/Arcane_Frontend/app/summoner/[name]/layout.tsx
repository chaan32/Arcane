import type { Metadata } from "next";
import { parseSummonerSlug } from "@/utils/navigation";

export async function generateMetadata({
  params,
}: {
  params: Promise<{ name: string }>;
}): Promise<Metadata> {
  const summoner = parseSummonerSlug((await params).name).join("#");

  return {
    title: `${summoner} 전적`,
    description: `${summoner}의 리그 오브 레전드 전적과 ARCANE SCORE`,
  };
}

export default function Layout({ children }: { children: React.ReactNode }) {
  return children;
}
