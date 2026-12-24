import type { NextConfig } from "next";
import { PHASE_PRODUCTION_SERVER } from "next/constants";

const isDevelopment = process.env.NODE_ENV !== "production";

const FALLBACK_DDRAGON_VERSION = "16.24.1";

// 버전을 지정하지 않으면 빌드할 때 최신 Data Dragon 버전을 넣는다
const resolveDdragonVersion = async () => {
  const configured = process.env.NEXT_PUBLIC_DDRAGON_VERSION;
  if (configured && configured !== "latest") return configured;

  try {
    const response = await fetch(
      "https://ddragon.leagueoflegends.com/api/versions.json",
      { signal: AbortSignal.timeout(5000) }
    );
    const versions = (await response.json()) as string[];
    return versions[0] || FALLBACK_DDRAGON_VERSION;
  } catch {
    return FALLBACK_DDRAGON_VERSION;
  }
};

const apiOrigin = new URL(
  process.env.NEXT_PUBLIC_API_URL?.trim() || "http://localhost:8080"
).origin;

// 공략 본문은 외부 이미지를 허용하므로 img-src는 열어 둔다
// shortcut: 정적 페이지라 nonce를 못 써서 인라인 스크립트를 허용한다, 모든 페이지를 동적 렌더링하면 nonce로 바꾼다
const contentSecurityPolicy = [
  "default-src 'self'",
  `script-src 'self' 'unsafe-inline'${isDevelopment ? " 'unsafe-eval'" : ""}`,
  "style-src 'self' 'unsafe-inline'",
  "img-src 'self' data: blob: https: http:",
  "font-src 'self' data:",
  `connect-src 'self' ${apiOrigin} ${apiOrigin.replace(/^http/, "ws")} https://ddragon.leagueoflegends.com${isDevelopment ? " ws:" : ""}`,
  "object-src 'none'",
  "base-uri 'self'",
  "form-action 'self'",
  "frame-ancestors 'none'",
].join("; ");

const nextConfig: NextConfig = {
  headers: async () => [
    {
      source: "/:path*",
      headers: [
        { key: "Content-Security-Policy", value: contentSecurityPolicy },
        { key: "X-Frame-Options", value: "DENY" },
        { key: "X-Content-Type-Options", value: "nosniff" },
        { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
      ],
    },
  ],
  distDir: isDevelopment ? ".next-dev" : ".next",
  images: {
    minimumCacheTTL: 60 * 60 * 24 * 30,
    remotePatterns: [
      {
        protocol: "https",
        hostname: "ddragon.leagueoflegends.com",
      },
      {
        protocol: "https",
        hostname: "raw.communitydragon.org",
      },
    ],
  },
  webpack: (config, { dev }) => {
    if (dev) {
      config.cache = false;
    }
    return config;
  },
};

export default async function config(phase: string): Promise<NextConfig> {
  // 서버 실행 시점에는 값이 이미 번들에 들어 있다
  if (phase === PHASE_PRODUCTION_SERVER) return nextConfig;

  return {
    ...nextConfig,
    env: { NEXT_PUBLIC_DDRAGON_VERSION: await resolveDdragonVersion() },
  };
}
