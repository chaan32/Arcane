"use client";

import { useQuery } from "@tanstack/react-query";
import { Database, RefreshCw } from "lucide-react";
import { fetchDatabaseInventory } from "@/services/adminApi";
import type { DatabaseInventory } from "@/services/adminApi";

const labels: Record<string, string> = {
  match_info: "저장된 경기",
  match_participant: "경기 참가 기록",
  summoner: "소환사",
  champion: "챔피언",
  users: "회원",
  guide: "공략",
  comment: "댓글",
  patch_note: "패치노트",
  guide_chat_room: "채팅방",
  guide_chat_message: "채팅 메시지",
  guide_contents: "공략 본문",
  riot_match_participant_raw: "경기 참가자 원본",
};

const featured = [
  { name: "match_info", unit: "경기" },
  { name: "summoner", unit: "명" },
  { name: "match_participant", unit: "건" },
  { name: "guide", unit: "개" },
] as const;

const numberFormat = new Intl.NumberFormat("ko-KR");

function StorageTable({
  name,
  itemName,
  store,
}: {
  name: string;
  itemName: string;
  store: DatabaseInventory["mysql"];
}) {
  return (
    <div className="min-w-0 overflow-hidden rounded-lg bg-white ring-1 ring-line">
      <h3 className="border-b border-line px-4 py-3 text-sm font-bold">
        {name} <span className="ml-1 font-normal text-muted">{itemName}</span>
      </h3>
      {!store.available ? (
        <p className="p-4 text-sm text-loss">저장소에 연결하지 못했습니다.</p>
      ) : store.entries.length === 0 ? (
        <p className="p-4 text-sm text-muted">조회할 {itemName}이 없습니다.</p>
      ) : (
        <div className="max-h-80 overflow-auto">
          <table className="w-full text-left text-sm">
            <thead className="sticky top-0 bg-subtle text-xs text-muted">
              <tr>
                <th scope="col" className="px-4 py-2">이름</th>
                <th scope="col" className="px-4 py-2 text-right">저장 건수</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-line">
              {store.entries.map(({ name: entry, count }) => (
                <tr key={entry}>
                  <th scope="row" className="break-all px-4 py-2 font-normal">
                    {labels[entry] && <span className="mr-2 font-semibold">{labels[entry]}</span>}
                    <code className="text-xs text-muted">{entry}</code>
                  </th>
                  <td className="whitespace-nowrap px-4 py-2 text-right font-semibold tabular-nums">
                    {count === null ? "조회 실패" : numberFormat.format(count)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

export function DatabaseInventoryPanel() {
  const { data, isPending, isFetching, isError, refetch } = useQuery({
    queryKey: ["admin", "database-inventory"],
    queryFn: ({ signal }) => fetchDatabaseInventory(signal),
    refetchOnWindowFocus: false,
    staleTime: 60_000,
    retry: false,
  });

  return (
    <section className="mt-5 rounded-xl bg-subtle p-5 ring-1 ring-line" aria-labelledby="database-inventory">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="database-inventory" className="flex items-center gap-2 text-xl font-bold">
          <Database className="h-5 w-5 text-primary" aria-hidden="true" />
          DB 저장 현황
        </h2>
        <div className="flex items-center gap-3">
          {data && (
            <time dateTime={data.checkedAt} className="text-xs text-muted">
              확인 {new Date(data.checkedAt).toLocaleTimeString("ko-KR")}
            </time>
          )}
          <button type="button" onClick={() => void refetch()} disabled={isFetching}
            className="inline-flex items-center gap-2 rounded-md bg-white px-3 py-2 text-sm font-semibold text-primary ring-1 ring-line disabled:opacity-50">
            <RefreshCw className={isFetching ? "h-4 w-4 animate-spin" : "h-4 w-4"} aria-hidden="true" />
            건수 새로고침
          </button>
        </div>
      </div>
      {isPending && <p className="mt-3 text-sm text-muted" role="status">저장 건수를 확인하는 중입니다.</p>}
      {isError && <p className="mt-3 text-sm text-loss" role="status">
        {data ? "새로고침에 실패해 마지막 확인 결과를 표시합니다." : "DB 저장 현황을 불러오지 못했습니다."}
      </p>}
      {data && (
        <>
          <dl className="mt-4 grid grid-cols-2 gap-3 lg:grid-cols-4">
            {featured.map(({ name, unit }) => {
              const count = data.mysql.entries.find((entry) => entry.name === name)?.count;
              return (
                <div key={name} className="rounded-lg bg-white p-4 ring-1 ring-line">
                  <dt className="text-sm font-semibold text-muted">{labels[name]}</dt>
                  <dd className="mt-1 text-xl font-bold tabular-nums">
                    {count == null ? "—" : `${numberFormat.format(count)}${unit}`}
                  </dd>
                </div>
              );
            })}
          </dl>
          <div className="mt-4 grid gap-3 lg:grid-cols-2">
            <StorageTable name="MySQL" itemName="테이블" store={data.mysql} />
            <StorageTable name="MongoDB" itemName="컬렉션" store={data.mongodb} />
          </div>
        </>
      )}
    </section>
  );
}
