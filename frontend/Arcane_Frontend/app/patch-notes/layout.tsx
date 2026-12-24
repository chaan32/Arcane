import type { Metadata } from "next";

export const metadata: Metadata = {
  title: "패치노트",
  description: "공식 패치노트와 챔피언별 변경 이력",
};

export default function Layout({ children }: { children: React.ReactNode }) {
  return children;
}
