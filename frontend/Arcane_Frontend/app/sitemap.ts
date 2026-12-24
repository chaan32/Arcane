import type { MetadataRoute } from "next";
import { SITE_URL } from "@/constants/site";
import { DDRAGON_VERSION } from "@/services/dataDragonApi";

const getChampionPaths = async () => {
  try {
    const response = await fetch(
      `https://ddragon.leagueoflegends.com/cdn/${DDRAGON_VERSION}/data/ko_KR/champion.json`,
      { signal: AbortSignal.timeout(5000) }
    );
    const { data } = (await response.json()) as { data: object };
    return Object.keys(data).map((name) => `/champions/${name}`);
  } catch {
    // 챔피언 목록을 못 받아도 빌드는 막지 않는다
    return [];
  }
};

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  const paths = [
    "",
    "/champions",
    "/ranking",
    "/guides",
    "/patch-notes",
    ...(await getChampionPaths()),
  ];

  return paths.map((path) => ({ url: `${SITE_URL}${path}` }));
}
