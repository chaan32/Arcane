"use client";

import { Suspense, useCallback, useEffect, useState, type FormEvent } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { getAuthToken, isAuthErrorResponse, signOutForAuthError } from "@/lib/auth";
import { apiFetch } from "@/services/apiClient";

type Player = {
  riotIdGameName?: string;
  riotIdTagline?: string;
  challenges?: Record<string, number>;
  [key: string]: unknown;
};
type Match = { metadata: { matchId: string }; info: { participants: Player[] } };
type Scores = Record<string, number>;

const csvCell = (value: unknown): string => {
  if (typeof value === "number" || typeof value === "boolean") return String(value);
  const text = typeof value === "string" ? value : "";
  const safe = /^[\s]*[=+@-]|^[\t\r\n]/.test(text) ? "'" + text : text;
  return '"' + safe.replaceAll('"', '""') + '"';
};

function downloadCsv(matches: Match[], scores: Scores) {
  const players = matches.flatMap(({ info }) => info.participants);
  const scalarKeys = [...new Set(players.flatMap((player) => Object.keys(player)
    .filter((key) => typeof player[key] !== "object" && player[key] !== undefined)))];
  const challengeKeys = [...new Set(players.flatMap((player) => Object.keys(player.challenges ?? {})))];
  const rows: unknown[][] = [[...scalarKeys, ...challengeKeys.map((key) => "challenge_" + key), "performanceScore"]];
  matches.forEach((match, game) => {
    match.info.participants.forEach((player, index) => {
      rows.push([...scalarKeys.map((key) => player[key] ?? 0),
        ...challengeKeys.map((key) => player.challenges?.[key] ?? 0),
        scores[game + "_" + index] ?? 0]);
    });
  });
  const url = URL.createObjectURL(new Blob(["\ufeff", rows.map((row) => row.map(csvCell).join(",")).join("\n")],
    { type: "text/csv;charset=utf-8" }));
  const link = document.createElement("a");
  link.href = url;
  link.download = "League_AI_Dataset_" + Date.now() + ".csv";
  link.click();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function TunePage() {
  const initialPuuid = useSearchParams().get("puuid") ?? "";
  const [puuid, setPuuid] = useState(initialPuuid);
  const [matches, setMatches] = useState<Match[]>([]);
  const [scores, setScores] = useState<Scores>({});
  const [status, setStatus] = useState("관리자 계정을 확인하는 중입니다.");
  const [authorized, setAuthorized] = useState(false);
  const [loading, setLoading] = useState(false);

  const authenticatedGet = useCallback(async (path: string, signal?: AbortSignal) => {
    const token = getAuthToken();
    if (!token) throw new Error("관리자 계정으로 로그인해주세요.");
    const res = await apiFetch(path, { headers: { Authorization: "Bearer " + token }, signal });
    if (res.status === 401 || res.status === 403) {
      const data: unknown = await res.json().catch(() => null);
      if (isAuthErrorResponse(res.status, data)) signOutForAuthError();
      setAuthorized(false);
      setMatches([]);
      throw new Error("관리자 계정으로 로그인해주세요.");
    }
    if (!res.ok) throw new Error("데이터를 불러오지 못했습니다.");
    return res;
  }, []);

  const loadMatches = useCallback(async (value: string, signal?: AbortSignal) => {
    const res = await authenticatedGet("/api/v1/tune/learning-data?puuid=" + encodeURIComponent(value), signal);
    const data = await res.json() as Match[];
    if (signal?.aborted) return;
    setMatches(data);
    setScores({});
    setStatus(data.length ? "" : "표시할 경기 데이터가 없습니다.");
  }, [authenticatedGet]);

  useEffect(() => {
    const controller = new AbortController();
    async function initialize() {
      try {
        await authenticatedGet("/api/v1/tune/access", controller.signal);
        if (controller.signal.aborted) return;
        setAuthorized(true);
        setStatus("");
        if (initialPuuid) {
          setLoading(true);
          await loadMatches(initialPuuid, controller.signal);
        }
      } catch (error) {
        if (!controller.signal.aborted) setStatus(error instanceof Error ? error.message : "접근 권한을 확인하지 못했습니다.");
      } finally {
        if (!controller.signal.aborted) setLoading(false);
      }
    }
    void initialize();
    return () => controller.abort();
  }, [initialPuuid, authenticatedGet, loadMatches]);



  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!authorized || !puuid.trim()) return;
    setLoading(true);
    setMatches([]);
    setStatus("");
    try {
      await loadMatches(puuid.trim());
    } catch (error) {
      setStatus(error instanceof Error ? error.message : "데이터를 불러오지 못했습니다.");
    } finally {
      setLoading(false);
    }
  }

  return (
    <main className="mx-auto max-w-5xl px-4 py-10">
      <Link href="/admin" className="font-medium text-primary">관리자 대시보드</Link>
      <h1 className="mt-4 text-3xl font-bold">AI 학습 데이터 채점</h1>
      {authorized && (
        <form onSubmit={submit} className="my-5 flex flex-wrap items-center gap-3">
          <label htmlFor="puuid" className="font-semibold">소환사 PUUID</label>
          <input id="puuid" value={puuid} required maxLength={128} onChange={(event) => setPuuid(event.target.value)}
            className="min-w-52 flex-1 rounded border border-line bg-white px-3 py-2" />
          <button disabled={loading} className="rounded bg-primary px-4 py-2 text-white disabled:opacity-50">데이터 불러오기</button>
        </form>
      )}
      {(status || loading) && <p role="status" className="my-4 text-muted">{loading ? "데이터를 불러오는 중입니다." : status}</p>}
      {authorized && matches.map((match, game) => (
        <section key={match.metadata.matchId + "-" + game} className="mb-4 rounded-lg border border-line bg-white p-5">
          <h2 className="font-bold">{match.metadata.matchId}</h2>
          <div className="mt-3 grid gap-5 sm:grid-cols-2">
            {[0, 5].map((offset) => (
              <div key={offset}>
                <h3 className="my-2 font-semibold">{offset === 0 ? "블루 팀" : "레드 팀"}</h3>
                {match.info.participants.slice(offset, offset + 5).map((player, index) => {
                  const key = game + "_" + (offset + index);
                  return <label key={key} className="flex items-center justify-between gap-2 border-b border-line py-2">
                    <span>{player.riotIdGameName} #{player.riotIdTagline}</span>
                    <input type="number" min={0} max={100} value={scores[key] ?? ""} placeholder="점수"
                      onChange={(event) => setScores((previous) => ({ ...previous,
                        [key]: Math.max(0, Math.min(100, Number(event.target.value))) }))}
                      className="w-20 rounded border border-line px-2 py-1" />
                  </label>;
                })}
              </div>
            ))}
          </div>
        </section>
      ))}
      {authorized && matches.length > 0 && (
        <button type="button" onClick={() => downloadCsv(matches, scores)} className="rounded bg-primary px-4 py-2 text-white">
          CSV 다운로드
        </button>
      )}
    </main>
  );
}

export default function AdminTunePage() {
  return <Suspense fallback={<p role="status">페이지를 불러오는 중입니다.</p>}><TunePage /></Suspense>;
}
