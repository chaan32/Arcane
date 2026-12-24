import type { Metadata } from "next";
// 화면에 나온 글자 조각만 내려받는 Pretendard
import "pretendard/dist/web/variable/pretendardvariable-dynamic-subset.css";
import "./globals.css";
import Header from "../components/layout/Header";
import { Footer } from "../components/layout/Footer";
import { SITE_URL } from "@/constants/site";
import ReactQueryProvider from "@/providers/ReactQueryProvider";

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  title: { default: "ARCANE | 아케인", template: "%s | ARCANE" },
  description: "아케인 | 리그오브레전드 전적 검색",
  openGraph: { type: "website", siteName: "ARCANE", locale: "ko_KR" },
  twitter: { card: "summary_large_image" },
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="ko">
      <head>
        <link rel="dns-prefetch" href="https://ddragon.leagueoflegends.com" />
        <link rel="dns-prefetch" href="https://raw.communitydragon.org" />
      </head>
      <body>
        <ReactQueryProvider>
          <Header />
          <main className="pt-16">{children}</main>
          <Footer />
        </ReactQueryProvider>
      </body>
    </html>
  );
}
