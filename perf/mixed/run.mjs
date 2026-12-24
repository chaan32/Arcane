// 혼합 트래픽 시험: stored 60% / refresh 30% / "더 보기" 10%, 푸아송 도착.
// 사용: node run.mjs <라벨> [rps=0.25] [초=600] [대기초=300] [miss 풀 시작 위치=0]
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { setTimeout as sleep } from 'node:timers/promises';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const [label = 'run', rpsArg = '0.25', secArg = '600', graceArg = '300', offsetArg = '0'] = process.argv.slice(2);
const RPS = Number(rpsArg), SECONDS = Number(secArg), GRACE = Number(graceArg), OFFSET = Number(offsetArg);
const BASE = process.env.API ?? 'http://localhost:8080';
const dir = join(dirname(fileURLToPath(import.meta.url)), 'results');
mkdirSync(dir, { recursive: true });
const pools = JSON.parse(readFileSync(join(dir, process.env.POOLS || 'pools.json'), 'utf8'));
let seed = 42; // 같은 요청 순서를 모든 구성에 보여 주려고 고정한다
const rand = () => { seed |= 0; seed = (seed + 0x6D2B79F5) | 0; let t = Math.imul(seed ^ (seed >>> 15), 1 | seed); t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t; return ((t ^ (t >>> 14)) >>> 0) / 4294967296; };
const q = ([g, t]) => `gameName=${encodeURIComponent(g)}&tagLine=${encodeURIComponent(t)}`;

const records = [];
const jobs = [];
let missIndex = OFFSET, hitIndex = 0;
let invalid = false, lastTick = Date.now();
const ticker = setInterval(() => { const now = Date.now(); if (now - lastTick > 5000) invalid = true; lastTick = now; }, 1000);

async function timed(type, url, init) {
  const started = performance.now();
  try {
    const res = await fetch(url, { ...init, signal: AbortSignal.timeout(60_000) });
    const text = await res.text();
    return { type, status: res.status, ms: performance.now() - started, body: text };
  } catch (error) {
    return { type, status: 0, ms: performance.now() - started, body: '', error: error.name };
  }
}

async function stored() {
  const pick = pools.hit[hitIndex++ % pools.hit.length];
  const r = await timed('stored', `${BASE}/api/v1/summoner/matches/stored?${q(pick)}`);
  records.push({ type: r.type, status: r.status, ms: r.ms });
}

async function more() {
  const pick = pools.hit[hitIndex++ % pools.hit.length];
  const r = await timed('more', `${BASE}/api/v1/summoner/matches/1?${q(pick)}&refresh=false`);
  records.push({ type: r.type, status: r.status, ms: r.ms });
}

async function refresh() {
  const pick = pools.miss[missIndex++];
  if (!pick) { records.push({ type: 'refresh', status: -1, ms: 0 }); return; }
  const r = await timed('refresh', `${BASE}/api/v1/summoner/matches/refresh?${q(pick)}`, { method: 'POST' });
  const rec = { type: 'refresh', status: r.status, ms: r.ms };
  records.push(rec);
  if (r.status !== 202) return;
  const job = { id: JSON.parse(r.body).jobId, started: performance.now(), waiting: false, final: null, doneMs: null };
  jobs.push(job);
}

async function pollJobs(deadline) {
  while (performance.now() < deadline) {
    const open = jobs.filter(j => !j.final);
    if (!open.length && deadline === Infinity) return;
    await Promise.all(open.map(async job => {
      const r = await timed('status', `${BASE}/api/v1/summoner/matches/refresh/${job.id}`);
      if (r.status !== 200) return;
      const status = JSON.parse(r.body).status;
      if (status === 'WAITING') job.waiting = true;
      if (status === 'COMPLETED' || status === 'FAILED') { job.final = status; job.doneMs = performance.now() - job.started; }
    }));
    await sleep(3000);
  }
}

const start = performance.now();
const end = start + SECONDS * 1000;
const poller = pollJobs(end + GRACE * 1000);
const inflight = [];
let next = start;
while (next < end) {
  next += -Math.log(1 - rand()) / RPS * 1000;
  if (next >= end) break;
  const wait = next - performance.now();
  if (wait > 0) await sleep(wait);
  const roll = rand();
  inflight.push((roll < 0.6 ? stored() : roll < 0.9 ? refresh() : more()));
}
await Promise.all(inflight);
await poller;
clearInterval(ticker);

const pct = (values, p) => values.length ? [...values].sort((a, b) => a - b)[Math.min(values.length - 1, Math.ceil(values.length * p) - 1)] : null;
const summary = { label, rps: RPS, seconds: SECONDS, invalid, requests: records.length, byType: {}, jobs: {} };
for (const type of ['stored', 'refresh', 'more']) {
  const rows = records.filter(r => r.type === type);
  const ms = rows.filter(r => r.status >= 200 && r.status < 300).map(r => r.ms);
  summary.byType[type] = { n: rows.length, ok: ms.length, status429: rows.filter(r => r.status === 429).length,
    otherFail: rows.filter(r => r.status !== 429 && !(r.status >= 200 && r.status < 300)).length,
    p50: pct(ms, 0.5)?.toFixed(0), p95: pct(ms, 0.95)?.toFixed(0) };
}
const done = jobs.filter(j => j.final === 'COMPLETED').map(j => j.doneMs / 1000);
summary.jobs = { accepted: jobs.length, completed: done.length, failed: jobs.filter(j => j.final === 'FAILED').length,
  unfinished: jobs.filter(j => !j.final).length, everWaiting: jobs.filter(j => j.waiting).length,
  completeP50s: pct(done, 0.5)?.toFixed(0), completeP95s: pct(done, 0.95)?.toFixed(0), completeMaxS: done.length ? Math.max(...done).toFixed(0) : null };
const file = join(dir, `${label}.json`);
writeFileSync(file, JSON.stringify({ summary, records, jobs }, null, 1));
console.log(JSON.stringify(summary, null, 1));
console.log('저장:', file);
