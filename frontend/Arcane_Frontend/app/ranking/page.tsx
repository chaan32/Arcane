import {
  dehydrate,
  HydrationBoundary,
  QueryClient,
} from "@tanstack/react-query";
import { rankingQueryOptions } from "@/services/rankingApi";
import { RankingView } from "./_components/RankingView";

// 첫 페이지를 담은 화면을 만들어 두고 1분마다 새로 만든다
export const revalidate = 60;

export default async function RankingPage() {
  const queryClient = new QueryClient();

  // 실패해도 던지지 않는다. 데이터가 빠지면 브라우저가 직접 요청한다
  await queryClient.prefetchQuery(rankingQueryOptions("all", 1));

  return (
    <HydrationBoundary state={dehydrate(queryClient)}>
      <RankingView />
    </HydrationBoundary>
  );
}
