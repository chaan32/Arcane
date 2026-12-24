import type { Metadata } from "next";

export const metadata: Metadata = {
  title: { default: "챔피언 분석", template: "%s | ARCANE" },
  description: "라인별 챔피언 티어와 승률",
};

export default function Layout({ children }: { children: React.ReactNode }) {
  return children;
}
