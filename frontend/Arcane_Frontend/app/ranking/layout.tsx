import type { Metadata } from "next";

export const metadata: Metadata = {
  title: "소환사 랭킹",
  description: "챌린저, 그랜드마스터, 마스터 랭킹",
};

export default function Layout({ children }: { children: React.ReactNode }) {
  return children;
}
