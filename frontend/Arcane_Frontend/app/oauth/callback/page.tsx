import { Suspense } from "react";
import OAuthCallbackClient from "./OAuthCallbackClient";

export default function OAuthCallbackPage() {
  return (
    <Suspense
      fallback={
        <main className="min-h-screen bg-canvas px-4 py-16 text-ink">
          <section className="mx-auto max-w-[32rem] rounded-xl border border-line bg-white px-8 py-10 text-center">
            <h1 className="text-2xl font-bold">로그인 처리 중입니다</h1>
          </section>
        </main>
      }
    >
      <OAuthCallbackClient />
    </Suspense>
  );
}
