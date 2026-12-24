"use client";

import Image from "next/image";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { exchangeOAuthCode, getRedirectAfterLogin, saveOAuthLogin } from "@/lib/auth";

type CallbackState = "loading" | "success" | "error";

export default function OAuthCallbackClient() {
  const router = useRouter();
  const searchParams = useSearchParams();
  const [state, setState] = useState<CallbackState>("loading");
  const [errorMessage, setErrorMessage] = useState("");
  const exchange = useRef<ReturnType<typeof exchangeOAuthCode> | null>(null);

  useEffect(() => {
    const error = searchParams.get("error");
    if (error) {
      setErrorMessage(searchParams.get("message") ?? "OAuth 인증 정보를 확인하지 못했습니다.");
      setState("error");
      return;
    }

    if (!exchange.current) {
      const code = new URLSearchParams(window.location.hash.slice(1)).get("code");
      if (!code) {
        setState("error");
        return;
      }
      window.history.replaceState(window.history.state, "", window.location.pathname);
      exchange.current = exchangeOAuthCode(code);
    }

    let active = true;
    exchange.current.then((result) => {
      if (!active) return;
      saveOAuthLogin({ ...result, userId: String(result.userId), nickName: result.nickName ?? "" });
      setState("success");
      router.replace(result.needsOnboarding ? "/auth/onboarding" : getRedirectAfterLogin());
    }).catch((failure: unknown) => {
      if (!active) return;
      setErrorMessage(failure instanceof Error ? failure.message : "소셜 로그인을 완료하지 못했습니다.");
      setState("error");
    });

    return () => { active = false; };
  }, [router, searchParams]);

  return (
    <main className="min-h-screen bg-canvas px-4 py-16 text-ink">
      <section className="mx-auto flex max-w-[32rem] flex-col items-center rounded-xl border border-line bg-white px-8 py-10 text-center">
        <Image
          src={state === "error" ? "/sad_mumu.png" : "/sad_lulu.png"}
          alt="OAuth 로그인 상태"
          width={132}
          height={132}
          className="h-32 w-32 object-contain"
          priority
        />
        <h1 className="mt-5 text-2xl font-bold">
          {state === "error" ? "로그인에 실패했습니다" : "로그인 처리 중입니다"}
        </h1>
        <p className="mt-3 break-keep text-sm font-medium leading-6 text-muted">
          {state === "error"
            ? errorMessage || "OAuth 인증 정보를 확인하지 못했습니다. 잠시 후 다시 시도해주세요."
            : "계정 정보를 저장하고 원래 화면으로 돌아가는 중입니다."}
        </p>
        {state === "error" && (
          <div className="mt-6 flex flex-wrap justify-center gap-2">
            <Link
              href="/me"
              className="inline-flex h-11 items-center justify-center rounded-md bg-primary px-5 text-sm font-semibold text-white"
            >
              내 정보로 돌아가기
            </Link>
            <Link
              href="/"
              className="inline-flex h-11 items-center justify-center rounded-md border border-line bg-tint px-5 text-sm font-semibold text-primary"
            >
              메인으로
            </Link>
          </div>
        )}
        {state !== "error" && (
          <div className="mt-6 h-2 w-full overflow-hidden rounded-full bg-tint">
            <div className="h-full w-1/2 animate-[oauthLoading_1s_ease-in-out_infinite] rounded-full bg-primary" />
          </div>
        )}
      </section>
      <style jsx global>{`
        @keyframes oauthLoading {
          0% {
            transform: translateX(-100%);
          }
          50% {
            transform: translateX(60%);
          }
          100% {
            transform: translateX(220%);
          }
        }
      `}</style>
    </main>
  );
}
