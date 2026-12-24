import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { setTimeout } from 'node:timers/promises';
import { test } from 'node:test';

import { createGateway } from './server.mjs';

const matchIds = '/lol/match/v5/matches/by-puuid/A1/ids?start=0&count=20';
const headers = { 'x-riot-token': 'fake-token' };

async function listen(t, server) {
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => new Promise(resolve => {
    server.close(resolve);
    server.closeAllConnections();
  }));
  return `http://127.0.0.1:${server.address().port}`;
}

function request(gateway, lane) {
  return fetch(gateway + '/' + lane + matchIds, { headers });
}

test('Worker burst cannot spend the interactive allowance', async t => {
  const calls = [];
  const upstream = await listen(t, createServer((req, res) => {
    calls.push([req.url, req.headers['x-riot-token']]);
    res.writeHead(200, { 'content-type': 'application/json' });
    res.end('["KR_GATEWAY_TEST"]');
  }));
  let clock = 0;
  const gateway = await listen(t, createGateway({
    upstream, shortLimit: 8, longLimit: 20, maxInflight: 10, workerInflight: 9, now: () => clock,
  }));
  const burst = await Promise.all(Array.from({ length: 10 }, async () => {
    const response = await request(gateway, 'worker');
    await response.text();
    return response.status;
  }));
  assert.equal(burst.filter(status => status === 200).length, 4);
  assert.equal(burst.filter(status => status === 429).length, 6);

  const interactive = await Promise.all(Array.from({ length: 4 }, async () => {
    const response = await request(gateway, 'interactive');
    assert.equal(response.status, 200);
    return response.json();
  }));
  assert.deepEqual(interactive, Array.from({ length: 4 }, () => ['KR_GATEWAY_TEST']));
  const atLimit = await request(gateway, 'interactive');
  assert.equal(atLimit.status, 429);
  assert.equal(atLimit.headers.get('retry-after'), '1');
  assert.deepEqual(calls, Array.from({ length: 8 }, () => [matchIds, 'fake-token']));

  clock = 1000;
  const recovered = await request(gateway, 'interactive');
  assert.equal(recovered.status, 200);
  await recovered.text();

  const metrics = await (await fetch(gateway + '/metrics')).text();
  assert.match(metrics, /lane="worker",outcome="limited"\} 6/);
  assert.match(metrics, /lane="interactive",outcome="forwarded"\} 5/);
});

test('Worker inflight limit leaves a slot for an interactive request', async t => {
  let release;
  let markReceived;
  const received = new Promise(resolve => { markReceived = resolve; });
  const block = new Promise(resolve => { release = resolve; });
  const upstream = await listen(t, createServer(async (req, res) => {
    if (req.url.includes('A1')) {
      markReceived();
      await block;
    }
    res.end('[]');
  }));
  const gateway = await listen(t, createGateway({ upstream, maxInflight: 2, workerInflight: 1 }));
  const pending = request(gateway, 'worker');
  try {
    await Promise.race([received, setTimeout(2000).then(() => { throw new Error('Upstream did not receive request'); })]);
    assert.equal((await request(gateway, 'worker')).status, 429);
    const interactive = await fetch(gateway + '/interactive' + matchIds.replace('A1', 'B1'), { headers });
    assert.equal(interactive.status, 200);
    await interactive.text();
  } finally {
    release();
    assert.equal((await pending).status, 200);
  }
});

test('Riot 429 stops both lanes until Retry-After and does not switch credentials', async t => {
  let calls = 0;
  const upstream = await listen(t, createServer((req, res) => {
    if (++calls === 1) {
      res.writeHead(429, { 'retry-after': '3' });
    }
    res.end('[]');
  }));
  let clock = 0;
  const gateway = await listen(t, createGateway({ upstream, now: () => clock }));
  const first = await request(gateway, 'worker');
  assert.equal(first.status, 429);
  assert.equal(first.headers.get('retry-after'), '3');
  await first.text();
  clock = 1000;
  const blocked = await request(gateway, 'interactive');
  assert.equal(blocked.status, 429);
  assert.equal(blocked.headers.get('retry-after'), '2');
  assert.equal(calls, 1);
  clock = 3000;
  assert.equal((await request(gateway, 'interactive')).status, 200);
  assert.equal(calls, 2);
});

test('Long request budget remains enforced after short windows turn over', async t => {
  const upstream = await listen(t, createServer((req, res) => res.end('[]')));
  let clock = 0;
  const gateway = await listen(t, createGateway({ upstream, shortLimit: 2, longLimit: 3, now: () => clock }));
  for (const instant of [0, 1000, 2000]) {
    clock = instant;
    const response = await request(gateway, 'interactive');
    assert.equal(response.status, 200);
    await response.text();
  }
  clock = 3000;
  const limited = await request(gateway, 'interactive');
  assert.equal(limited.status, 429);
  assert.equal(limited.headers.get('retry-after'), '117');
});

test('Gateway only forwards authorized Match-v5 paths with a token', async t => {
  let calls = 0;
  const upstream = await listen(t, createServer((req, res) => { calls++; res.end('[]'); }));
  const gateway = await listen(t, createGateway({ upstream }));
  assert.equal((await fetch(gateway + '/interactive/riot/account/v1/accounts', { headers })).status, 404);
  assert.equal((await fetch(gateway + '/interactive' + matchIds)).status, 400);
  assert.equal(calls, 0);
});

test('A method-limited credential pauses only that key and endpoint', async t => {
  const calls = [];
  const upstream = await listen(t, createServer((req, res) => {
    calls.push([req.headers['x-riot-token'], req.url]);
    if (calls.length === 1) {
      res.writeHead(429, { 'retry-after': '3', 'x-rate-limit-type': 'method' });
    }
    res.end('[]');
  }));
  let clock = 0;
  const gateway = await listen(t, createGateway({ upstream, now: () => clock }));
  const first = await request(gateway, 'interactive');
  assert.equal(first.status, 429);
  assert.equal(first.headers.get('x-rate-limit-type'), 'method');
  await first.text();

  const results = await Promise.all([
    request(gateway, 'worker'),
    fetch(gateway + '/interactive' + matchIds.replace('A1', 'B1'), { headers: { 'x-riot-token': 'second-key' } }),
    fetch(gateway + '/worker/lol/match/v5/matches/KR_TEST', { headers }),
  ]);
  try {
    assert.equal(results[0].status, 429);
    assert.equal(results[0].headers.get('x-rate-limit-type'), 'method');
    assert.equal(results[1].status, 200);
    assert.equal(results[2].status, 200);
    assert.deepEqual(new Set(calls.map(call => JSON.stringify(call))), new Set([
      JSON.stringify(['fake-token', matchIds]),
      JSON.stringify(['second-key', matchIds.replace('A1', 'B1')]),
      JSON.stringify(['fake-token', '/lol/match/v5/matches/KR_TEST']),
    ]));
  } finally {
    await Promise.all(results.map(response => response.text()));
  }

  clock = 3000;
  const recovered = await request(gateway, 'worker');
  assert.equal(recovered.status, 200);
  await recovered.text();
});
