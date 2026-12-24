import type { Metadata } from "next";

export async function generateMetadata({
  params,
}: {
  params: Promise<{ name: string }>;
}): Promise<Metadata> {
  const champion = decodeURIComponent((await params).name);

  return {
    title: `${champion} 빌드`,
    description: `${champion}의 룬, 아이템, 승률 분석`,
  };
}

export default function Layout({ children }: { children: React.ReactNode }) {
  return children;
}
