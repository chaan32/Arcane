import type { Metadata } from "next";

export const metadata: Metadata = {
  title: "공략 게시판",
  description: "챔피언별 공략 모음",
};

export default function Layout({ children }: { children: React.ReactNode }) {
  return children;
}
