"use client";

import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ReactQueryDevtools } from "@tanstack/react-query-devtools";
import { useState } from "react";

const createQueryClient = () =>
  new QueryClient({
    defaultOptions: {
      queries: {
        staleTime: 1000 * 60,
        gcTime: 1000 * 60 * 10,
        refetchOnWindowFocus: false,
        retry: 1,
      },
    },
  });

const isDevelopment = process.env.NODE_ENV === "development";

export default function ReactQueryProvider({
  children,
}: {
  children: React.ReactNode;
}) {
  // 서버에서 요청끼리 캐시를 나눠 쓰면 옛 데이터로 화면을 만들 수 있어, 렌더링마다 새로 만든다
  const [queryClient] = useState(createQueryClient);

  return (
    <QueryClientProvider client={queryClient}>
      {children}
      {isDevelopment ? <ReactQueryDevtools initialIsOpen={false} /> : null}
    </QueryClientProvider>
  );
}
