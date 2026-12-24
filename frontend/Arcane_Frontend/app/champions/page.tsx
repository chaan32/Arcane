import {
  dehydrate,
  HydrationBoundary,
  QueryClient,
} from "@tanstack/react-query";
import { allChampionsQuery, allLaneTiersQuery } from "@/services/statisticsApi";
import { ChampionsView } from "./_components/ChampionsView";

// 데이터를 담은 화면을 만들어 두고 1분마다 새로 만든다
export const revalidate = 60;

export default async function ChampionsPage() {
  const queryClient = new QueryClient();

  // 실패해도 던지지 않는다. 데이터가 빠지면 브라우저가 직접 요청한다
  await Promise.all([
    queryClient.prefetchQuery(allLaneTiersQuery),
    queryClient.prefetchQuery(allChampionsQuery),
  ]);

  return (
    <HydrationBoundary state={dehydrate(queryClient)}>
      <ChampionsView />
    </HydrationBoundary>
  );
}
