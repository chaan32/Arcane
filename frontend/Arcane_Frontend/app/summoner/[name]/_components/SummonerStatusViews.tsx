"use client";

import { useEffect, useState } from "react";
import Image from "next/image";

type StatusViewProps = {
  message: string;
  onRetry: () => void;
};

const loadingFrames = Array.from(
  { length: 6 },
  (_, index) =>
    `/loading/loading_teemo_${String(index + 1).padStart(2, "0")}.png`
);

export function SummonerRateLimitView({ message, onRetry }: StatusViewProps) {
  return (
    <div className="flex min-h-screen items-center justify-center overflow-hidden bg-canvas px-5 py-24 text-ink">
      <div className="relative w-full max-w-[34rem] overflow-hidden rounded-xl border border-line bg-white px-8 py-10 text-center">
        <div className="mx-auto flex h-44 w-44 items-center justify-center rounded-xl bg-tint">
          <Image
            src="/sad_yumi.png"
            alt="요청 제한 안내 이미지"
            width={176}
            height={176}
            className="h-40 w-40 object-contain"
          />
        </div>
        <div className="mx-auto mt-6 w-fit rounded-md bg-tint px-4 py-1.5 text-sm font-semibold text-primary ring-1 ring-line">
          서버 내부 에러
        </div>
        <h1 className="mt-4 text-2xl font-bold tracking-normal text-ink lg:text-3xl">
          잠시 후 다시 시도해 주세요
        </h1>
        <p className="mx-auto mt-3 max-w-[28rem] break-keep text-base font-medium leading-7 text-muted">
          {message}
        </p>
        <button
          type="button"
          onClick={onRetry}
          className="mt-8 rounded-md bg-primary px-8 py-3.5 text-sm font-semibold text-white transition-colors hover:bg-primary-strong"
        >
          다시 검색하기
        </button>
      </div>
    </div>
  );
}

export function SummonerNotFoundView({ message, onRetry }: StatusViewProps) {
  return (
    <div className="flex min-h-screen items-center justify-center bg-canvas px-5 py-24 text-ink">
      <div className="relative w-full max-w-[54rem] overflow-hidden rounded-xl border border-line bg-white p-8 text-center lg:p-12">
        <div className="mx-auto mb-6 flex h-[13rem] w-full max-w-[22rem] items-center justify-center rounded-xl bg-tint">
          <Image
            src="/angry_lulu.png"
            alt="소환사를 찾지 못한 안내 이미지"
            width={352}
            height={208}
            className="h-full w-full object-contain px-5 py-4"
          />
        </div>
        <h1 className="text-3xl font-bold tracking-normal text-ink lg:text-4xl">
          소환사를 찾을 수 없습니다
        </h1>
        <p className="mx-auto mt-4 max-w-[35rem] break-keep text-lg font-medium leading-8 text-muted">
          {message}
        </p>
        <p className="mx-auto mt-3 max-w-[30rem] break-keep text-sm font-semibold leading-6 text-faint">
          이름이나 태그가 바뀌었을 수 있어요. 입력한 소환사명과 태그를 다시
          확인해 주세요.
        </p>
        <button
          type="button"
          onClick={onRetry}
          className="mt-8 rounded-md bg-primary px-8 py-3.5 text-sm font-semibold text-white transition-colors hover:bg-primary-strong"
        >
          다시 검색하기
        </button>
      </div>
    </div>
  );
}

export function SummonerLoadingView() {
  const [frameIndex, setFrameIndex] = useState(0);

  useEffect(() => {
    const intervalId = window.setInterval(() => {
      setFrameIndex((current) => (current + 1) % loadingFrames.length);
    }, 160);

    return () => window.clearInterval(intervalId);
  }, []);

  return (
    <div className="flex min-h-screen items-start justify-center overflow-hidden bg-canvas px-5 pb-24 pt-[13vh] text-ink">
      <div className="relative w-full max-w-[36rem] overflow-hidden rounded-xl border border-line bg-white px-9 py-12 text-center">
        <div className="mx-auto flex h-60 w-60 items-center justify-center rounded-xl bg-tint">
          <Image
            src={loadingFrames[frameIndex]}
            alt="전적 검색 로딩 이미지"
            width={240}
            height={240}
            className="h-56 w-56 object-contain"
          />
        </div>
        <h1 className="mt-7 text-3xl font-bold tracking-normal text-ink">
          전적을 불러오는 중
        </h1>
        <p className="mt-3 break-keep text-base font-medium leading-7 text-muted">
          Riot 데이터를 확인하고 있어요
        </p>
        <div className="mx-auto mt-7 flex w-44 items-center justify-center gap-2.5">
          {[0, 1, 2].map((dot) => (
            <span
              key={dot}
              className="h-3 w-3 animate-pulse rounded-full bg-primary opacity-50"
              style={{ animationDelay: `${dot * 160}ms` }}
            />
          ))}
        </div>
      </div>
    </div>
  );
}
