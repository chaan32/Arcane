"use client";

import LoadError from "@/components/common/LoadError";

export default function ErrorPage({ reset }: { reset: () => void }) {
  return (
    <div className="flex min-h-[calc(100svh-4rem)] items-center justify-center">
      <LoadError message="화면을 표시하지 못했습니다." onRetry={reset} />
    </div>
  );
}
