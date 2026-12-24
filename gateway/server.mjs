import { createHash } from 'node:crypto';
import { createWriteStream, mkdirSync } from 'node:fs';
import { readdir, unlink } from 'node:fs/promises';
import { createServer } from 'node:http';
import { join } from 'node:path';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';
import { pathToFileURL } from 'node:url';

import { createLedgerReserver, createLedgerSelector } from './ledger.mjs';

const route = /^\/(interactive|worker)(\/lol\/match\/v5\/matches\/(?:by-puuid\/[\w-]+\/ids|[\w-]+(?:\/timeline)?))$/;

const logFilePattern = /^arcane-gateway-log--\d{4}-\d{2}-\d{2}_\d{2}\.log$/;

export function createGatewayLogger(directory, clock = () => new Date()) {
  mkdirSync(directory, { recursive: true });
  let currentFile;
  let output;

  return (level, message) => {
    const utc = clock().toISOString();
    const file = `arcane-gateway-log--${utc.slice(0, 13).replace('T', '_')}.log`;
    if (file !== currentFile) {
      output?.end();
      currentFile = file;
      const stream = createWriteStream(join(directory, file), { flags: 'a', mode: 0o640 });
      stream.on('error', (error) => console.error('Gateway log file error:', error.code));
      output = stream;

      const cutoff = new Date(Date.parse(utc) - 24 * 60 * 60 * 1000)
        .toISOString().slice(0, 13).replace('T', '_');
      void readdir(directory).then((files) => Promise.all(
        files.filter((name) => logFilePattern.test(name) && name.slice('arcane-gateway-log--'.length, -4) < cutoff)
          .map((name) => unlink(join(directory, name)).catch((error) => {
            if (error.code !== 'ENOENT') throw error;
          })),
      )).catch((error) => console.error('Gateway log cleanup error:', error.code));
    }

    if (!output.destroyed && output.writableLength < 64 * 1024) {
      const timestamp = utc.slice(0, 23).replace('T', ' ');
      output.write(`${timestamp} ${level} [Gateway] | ${message}\n`);
    }
  };
}

class RequestWindow {
  constructor(limit, durationMs) {
    this.limit = limit;
    this.durationMs = durationMs;
    this.timestamps = new Float64Array(limit);
    this.first = 0;
    this.count = 0;
  }

  waitMs(now) {
    while (this.count && this.timestamps[this.first] + this.durationMs <= now) {
      this.first = (this.first + 1) % this.limit;
      this.count--;
    }
    return this.count === this.limit ? this.timestamps[this.first] + this.durationMs - now : 0;
  }

  admit(now) {
    this.timestamps[(this.first + this.count) % this.limit] = now;
    this.count++;
  }
}

export function createGateway({
  upstream = 'https://asia.api.riotgames.com',
  shortLimit = 20,
  longLimit = 100,
  workerPercent = 50,
  maxInflight = 8,
  workerInflight = 4,
  upstreamTimeoutMs = 8000,
  selector = null,
  now = () => performance.now(),
  log = () => {},
} = {}) {
  for (const limit of [shortLimit, longLimit]) {
    if (!Number.isInteger(limit) || limit < 2 || limit > 100_000) {
      throw new Error('Match request limits must be integers between 2 and 100000');
    }
  }
  if (!Number.isInteger(workerPercent) || workerPercent < 1 || workerPercent >= 100 ||
      !Number.isInteger(maxInflight) || !Number.isInteger(workerInflight) ||
      workerInflight < 1 || workerInflight >= maxInflight) {
    throw new Error('Worker limits must reserve capacity for interactive requests');
  }
  const origin = new URL(upstream);
  if (!['http:', 'https:'].includes(origin.protocol)) {
    throw new Error('Match upstream must use HTTP(S)');
  }

  const all = [new RequestWindow(shortLimit, 1000), new RequestWindow(longLimit, 120_000)];
  const worker = all.map(window => new RequestWindow(
    Math.max(1, Math.floor(window.limit * workerPercent / 100)), window.durationMs,
  ));
  const lanes = { interactive: 0, worker: 0 };
  const counters = new Map();
  const selections = new Map();
  let cooldownUntil = 0;
  const credentialCooldowns = new Map();

  function record(lane, outcome) {
    const key = `lane="${lane}",outcome="${outcome}"`;
    counters.set(key, (counters.get(key) ?? 0) + 1);
  }

  function respond(res, status, message, headers = {}) {
    res.writeHead(status, { 'content-type': 'application/json', ...headers });
    res.end(JSON.stringify({ message }));
  }

  return createServer(async (req, res) => {
    if (req.method !== 'GET') {
      respond(res, 405, 'Only GET requests are supported');
      return;
    }
    if (!req.url.startsWith('/') || req.url.startsWith('//') || req.url.includes('\\')) {
      respond(res, 400, 'Invalid request target');
      return;
    }
    const url = new URL(req.url, 'http://localhost');
    if (url.pathname === '/health') {
      respond(res, 200, 'ready');
      return;
    }
    if (url.pathname === '/metrics') {
      const lines = ['# TYPE arcane_match_gateway_requests_total counter'];
      for (const [labels, value] of counters) {
        lines.push(`arcane_match_gateway_requests_total{${labels}} ${value}`);
      }
      lines.push('# TYPE arcane_match_gateway_inflight gauge');
      for (const [lane, count] of Object.entries(lanes)) {
        lines.push(`arcane_match_gateway_inflight{lane="${lane}"} ${count}`);
      }
      lines.push('# TYPE arcane_match_gateway_key_selected_total counter');
      for (const [slot, value] of selections) {
        lines.push(`arcane_match_gateway_key_selected_total{slot="${slot}"} ${value}`);
      }
      res.writeHead(200, { 'content-type': 'text/plain; version=0.0.4' });
      res.end(lines.join('\n') + '\n');
      return;
    }

    const match = route.exec(url.pathname);
    if (!match) {
      respond(res, 404, 'Unknown match route');
      return;
    }
    const [, lane, path] = match;
    const operation = path.endsWith('/ids') ? 'ids' : path.endsWith('/timeline') ? 'timeline' : 'detail';
    const started = performance.now();
    res.once('finish', () => {
      const status = res.statusCode;
      const level = status >= 500 ? 'ERROR' : status >= 400 ? 'WARN' : 'INFO';
      log(level, `lane=${lane} | operation=${operation} | status=${status} | elapsedMs=${Math.round(performance.now() - started)}`);
    });
    const token = req.headers['x-riot-token'];
    if (typeof token !== 'string' || !token.trim()) {
      respond(res, 400, 'Missing Riot token');
      return;
    }

    // Design 1: with both keys and the second PUUID supplied, pick the key with the most room in the shared ledger.
    let usedToken = token;
    let usedPath = path;
    let slot = 1;
    const secondToken = req.headers['x-riot-token-2'];
    const secondPuuid = req.headers['x-arcane-alt-puuid'];
    const selecting = selector && lane === 'interactive' && operation === 'ids' &&
      typeof secondToken === 'string' && secondToken.trim() &&
      typeof secondPuuid === 'string' && /^[\w-]+$/.test(secondPuuid);
    if (selecting) {
      try {
        slot = await selector.choose([token, secondToken], 'IDS');
      } catch (error) {
        log('WARN', `key selection failed, using key 1 | reason=${error.code ?? error.name}`);
      }
      if (slot === 0) {
        record(lane, 'limited');
        respond(res, 429, 'Both Riot keys are at their limit', { 'retry-after': '1', 'cache-control': 'no-store' });
        return;
      }
      if (slot === 2) {
        usedToken = secondToken;
        usedPath = path.replace(/(by-puuid\/)[\w-]+(\/ids)$/, `$1${secondPuuid}$2`);
      }
      selections.set(String(slot), (selections.get(String(slot)) ?? 0) + 1);
    }

    const current = now();
    const fingerprint = createHash('sha256').update(usedToken).digest('hex');
    const appCooldown = credentialCooldowns.get(fingerprint) ?? 0;
    const methodKey = `${fingerprint}:${operation}`;
    const methodCooldown = credentialCooldowns.get(methodKey) ?? 0;
    // The shared ledger is the budget for selected requests; the gateway's own windows are not per key.
    const windows = selecting ? [] : lane === 'worker' ? [...all, ...worker] : all;
    const waitMs = Math.max(cooldownUntil - current, ...windows.map(window => window.waitMs(current)));
    const concurrencyFull = lanes.interactive + lanes.worker >= maxInflight ||
      (lane === 'worker' && lanes.worker >= workerInflight);
    if (waitMs > 0 || concurrencyFull) {
      record(lane, 'limited');
      respond(res, 429, 'Match gateway capacity is temporarily limited', {
        'retry-after': String(Math.max(1, Math.ceil(waitMs / 1000))),
        'cache-control': 'no-store',
      });
      return;
    }

    const tokenWaitMs = Math.max(appCooldown, methodCooldown) - current;
    if (tokenWaitMs > 0) {
      record(lane, 'credential_limited');
      respond(res, 429, 'Riot temporarily limited this credential', {
        'retry-after': String(Math.ceil(tokenWaitMs / 1000)),
        'x-rate-limit-type': appCooldown >= methodCooldown ? 'application' : 'method',
        'cache-control': 'no-store',
      });
      return;
    }

    windows.forEach(window => window.admit(current));
    lanes[lane]++;
    const disconnect = new AbortController();
    res.once('close', () => disconnect.abort());
    try {
      const destination = new URL(usedPath + url.search, origin);
      const upstreamResponse = await fetch(destination, {
        headers: { 'x-riot-token': usedToken },
        redirect: 'manual',
        signal: AbortSignal.any([disconnect.signal, AbortSignal.timeout(upstreamTimeoutMs)]),
      });
      const headers = {
        'content-type': upstreamResponse.headers.get('content-type') ?? 'application/json',
      };
      if (selecting) {
        headers['x-arcane-key-slot'] = String(slot);
        if (selector.reserves) headers['x-arcane-key-reserved'] = '1';
      }
      if (upstreamResponse.status === 429) {
        const retryAfter = upstreamResponse.headers.get('retry-after');
        const seconds = /^\d+$/.test(retryAfter ?? '') && Number.isSafeInteger(Number(retryAfter))
          ? Math.max(1, Number(retryAfter))
          : 120;
        const scope = upstreamResponse.headers.get('x-rate-limit-type')?.toLowerCase();
        const observedAt = now();
        const until = observedAt + seconds * 1000;
        if (scope === 'application' || scope === 'method') {
          for (const [key, expiry] of credentialCooldowns) {
            if (expiry <= observedAt) credentialCooldowns.delete(key);
          }
          const key = scope === 'application' ? fingerprint : methodKey;
          if (credentialCooldowns.has(key) || credentialCooldowns.size < 1024) {
            credentialCooldowns.set(key, Math.max(credentialCooldowns.get(key) ?? 0, until));
            headers['x-rate-limit-type'] = scope;
          } else {
            cooldownUntil = Math.max(cooldownUntil, until);
          }
        } else {
          cooldownUntil = Math.max(cooldownUntil, until);
        }
        headers['retry-after'] = String(seconds);
        headers['cache-control'] = 'no-store';
      }
      if (upstreamResponse.status >= 300 && upstreamResponse.status < 400) {
        await upstreamResponse.body?.cancel();
        record(lane, 'upstream_error');
        respond(res, 502, 'Unexpected Riot redirect');
        return;
      }
      record(lane, upstreamResponse.status === 429 ? 'upstream_429'
        : upstreamResponse.ok ? 'forwarded' : 'upstream_error');
      res.writeHead(upstreamResponse.status, headers);
      if (upstreamResponse.body) {
        await pipeline(Readable.fromWeb(upstreamResponse.body), res);
      } else {
        res.end();
      }
    } catch (error) {
      if (res.headersSent || res.destroyed) {
        res.destroy();
      } else {
        record(lane, 'upstream_error');
        respond(res, error.name === 'TimeoutError' ? 504 : 502, 'Riot match request failed');
      }
    } finally {
      lanes[lane]--;
    }
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const env = process.env;
  const log = createGatewayLogger(env.LOG_DIR ?? './logs');
  let selector = null;
  if (env.REDIS_HOST) {
    const { default: Redis } = await import('ioredis');
    const redis = new Redis({ host: env.REDIS_HOST, port: Number(env.REDIS_PORT ?? 6379), lazyConnect: false,
      maxRetriesPerRequest: 1, enableOfflineQueue: false });
    redis.on('error', (error) => log('WARN', `Redis error | code=${error.code ?? error.name}`));
    const make = env.KEY_SELECTION_MODE === 'reserve' ? createLedgerReserver : createLedgerSelector;
    selector = make(redis, {
      namespace: env.RIOT_WORKER_MATCH_BUDGET_NAMESPACE ?? 'arcane',
      shortLimit: Number(env.RIOT_WORKER_MATCH_SHORT_LIMIT ?? 20),
      longLimit: Number(env.RIOT_WORKER_MATCH_LONG_LIMIT ?? 100),
    });
  }
  createGateway({
    log,
    selector,
    upstream: env.RIOT_MATCH_UPSTREAM,
    shortLimit: Number(env.RIOT_MATCH_SHORT_LIMIT ?? 20),
    longLimit: Number(env.RIOT_MATCH_LONG_LIMIT ?? 100),
    workerPercent: Number(env.RIOT_MATCH_WORKER_PERCENT ?? 50),
    maxInflight: Number(env.RIOT_MATCH_MAX_INFLIGHT ?? 8),
    workerInflight: Number(env.RIOT_MATCH_WORKER_INFLIGHT ?? 4),
  }).listen(Number(env.PORT ?? 8090), '0.0.0.0', () => log('INFO', 'Gateway started'));
}
