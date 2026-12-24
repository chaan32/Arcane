// Design 1 race: gateway reads the ledger, the caller records usage after the response.
import { createServer } from 'node:http';
import { once } from 'node:events';
import { randomUUID } from 'node:crypto';
import Redis from '../../gateway/node_modules/ioredis/built/index.js';
import { createGateway } from '../../gateway/server.mjs';
import { createLedgerReserver, createLedgerSelector, credentialKey } from '../../gateway/ledger.mjs';

const N = Number(process.argv[2] ?? 500), CONC = Number(process.argv[3] ?? 100), LIMIT = 20, UPSTREAM_MS = Number(process.argv[4] ?? 80);
const redis = new Redis({ host: '127.0.0.1', port: 6379, db: 13 });
const namespace = `race-${randomUUID()}`;
const arrivals = { 'key-1': [], 'key-2': [] };
const upstream = createServer((req, res) => {
  arrivals[req.headers['x-riot-token']].push(performance.now());
  setTimeout(() => { res.writeHead(200, { 'content-type': 'application/json' }); res.end('[]'); }, UPSTREAM_MS);
}).listen(0, '127.0.0.1'); await once(upstream, 'listening');
const MODE = process.argv[5] ?? 'read'; // read = design 1, reserve = design 2
const selector = (MODE === 'reserve' ? createLedgerReserver : createLedgerSelector)(redis, { namespace, shortLimit: LIMIT, longLimit: 100000 });
const gw = createGateway({ upstream: `http://127.0.0.1:${upstream.address().port}`, selector, maxInflight: CONC + 10 }).listen(0, '127.0.0.1'); await once(gw, 'listening');
const base = `http://127.0.0.1:${gw.address().port}`;
const headers = { 'x-riot-token': 'key-1', 'x-riot-token-2': 'key-2', 'x-arcane-alt-puuid': 'P2' };
let next = 0; let denied = 0; const t0 = performance.now();
async function worker() {
  while (next++ < N) {
    const r = await fetch(`${base}/interactive/lol/match/v5/matches/by-puuid/P1/ids`, { headers });
    await r.text();
    if (r.status === 429) { denied++; continue; }
    const used = r.headers.get('x-arcane-key-slot') === '2' ? 'key-2' : 'key-1';
    if (MODE === 'reserve') continue; // design 2: the gateway already charged the key
    const [s, us] = await redis.time(); // design 1: the caller records the usage after the response
    await redis.zadd(`${credentialKey(namespace, used)}:requests`, Number(s) * 1000 + Math.floor(Number(us) / 1000), randomUUID());
  }
}
await Promise.all(Array.from({ length: CONC }, worker));
const maxIn = (arr, ms) => { arr.sort((a, b) => a - b); let best = 0, j = 0; for (let i = 0; i < arr.length; i++) { while (arr[i] - arr[j] >= ms) j++; best = Math.max(best, i - j + 1); } return best; };
console.log(JSON.stringify({ mode: MODE, n: N, conc: CONC, sec: +((performance.now() - t0) / 1000).toFixed(2),
  key1: arrivals['key-1'].length, key2: arrivals['key-2'].length,
  maxPer1s_key1: maxIn(arrivals['key-1'], 1000), maxPer1s_key2: maxIn(arrivals['key-2'], 1000), limit: LIMIT, denied }));
const keys = await redis.keys(`${namespace}:*`); if (keys.length) await redis.del(keys);
redis.disconnect(); gw.close(); upstream.close(); gw.closeAllConnections(); upstream.closeAllConnections();
