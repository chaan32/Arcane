"use client";

import { useEffect, useState } from "react";
import { fetchServiceReadiness, type ServiceReadiness } from "@/services/adminApi";

const roleNames = {
  API: "API 서버",
  WORKER: "전적 갱신 Worker",
  GATEWAY: "Riot Match Gateway",
  AI: "AI 추론 서버",
};

const statusLabels = {
  READY: ["정상", "bg-tint text-primary"],
  DEGRADED: ["제한 동작", "bg-[#fff1dc] text-[#a6560c]"],
  NOT_READY: ["준비 안 됨", "bg-loss-soft text-loss"],
  UNREACHABLE: ["연결 실패", "bg-loss-soft text-loss"],
  NOT_CONFIGURED: ["미설정", "bg-subtle text-muted"],
};

export function ServiceReadinessPanel() {
  const [readiness, setReadiness] = useState<ServiceReadiness>();
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const request = new AbortController();
    let timer: ReturnType<typeof setTimeout>;

    async function refresh() {
      try {
        const result = await fetchServiceReadiness(request.signal);
        if (!request.signal.aborted) {
          setReadiness(result);
          setFailed(false);
        }
      } catch {
        if (!request.signal.aborted) setFailed(true);
      } finally {
        if (!request.signal.aborted) timer = setTimeout(refresh, 15000);
      }
    }

    void refresh();
    return () => {
      request.abort();
      clearTimeout(timer);
    };
  }, []);

  return (
    <section className="mt-5 rounded-xl bg-subtle p-5 ring-1 ring-line" aria-labelledby="service-readiness">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 id="service-readiness" className="text-xl font-bold">서비스 준비 상태</h2>
        {readiness && (
          <time dateTime={readiness.checkedAt} className="text-xs text-faint">
            확인 {new Date(readiness.checkedAt).toLocaleTimeString("ko-KR")}
          </time>
        )}
      </div>
      {failed && (
        <p className="mt-3 text-sm text-loss" role="status">
          {readiness ? "상태 갱신에 실패했습니다. 마지막 확인 결과를 표시합니다." : "서버 상태를 불러오지 못했습니다."}
        </p>
      )}
      {!readiness && !failed && <p className="mt-3 text-sm text-muted">서버에 연결하는 중입니다.</p>}
      {readiness && (
        <ul className="mt-4 grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
          {readiness.services.map((service) => {
            const [label, tone] = statusLabels[service.status];
            return (
              <li key={service.role} className="rounded-lg bg-white p-4 ring-1 ring-line">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-bold">{roleNames[service.role]}</h3>
                  <span className={`rounded px-2 py-1 text-xs font-semibold ${tone}`}>{label}</span>
                </div>
                <p className="mt-2 text-sm text-muted">{service.message}</p>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
