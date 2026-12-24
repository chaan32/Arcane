import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createServer } from 'node:http';
import { test } from 'node:test';
import { randomUUID } from 'node:crypto';

import Redis from 'ioredis';

import { createGateway } from './server.mjs';
import { createLedgerReserver, createLedgerSelector, credentialKey } from './ledger.mjs';

const port = process.env.ARCANE_TEST_REDIS_PORT;
const skip = port ? false : 'ARCANE_TEST_REDIS_PORT is not set';
const ids = (puuid) => `/interactive/lol/match/v5/matches/by-puuid/${puuid}/ids?start=0&count=1`;

async function listen(t, server) {
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => new Promise(resolve => { server.close(resolve); server.closeAllConnections(); }));
  return `http://127.0.0.1:${server.address().port}`;
}

async function setup(t) {
  const redis = new Redis({ host: '127.0.0.1', port: Number(port), db: Number(process.env.ARCANE_TEST_REDIS_DATABASE ?? 13) });
  const namespace = `gw-test-${randomUUID()}`;
  t.after(async () => {
    const keys = await redis.keys(`${namespace}:*`);
    if (keys.length) await redis.del(keys);
    redis.disconnect();
  });
  const calls = [];
  const upstream = await listen(t, createServer((req, res) => {
    calls.push({ url: req.url, token: req.headers['x-riot-token'] });
    res.writeHead(200, { 'content-type': 'application/json' });
    res.end('[]');
  }));
  const selector = createLedgerSelector(redis, { namespace, shortLimit: 20, longLimit: 100 });
  const gateway = await listen(t, createGateway({ upstream, selector, shortLimit: 2, longLimit: 2 }));
  const use = async (token, count) => {
    const now = Date.now();
    for (let i = 0; i < count; i++) await redis.zadd(`${credentialKey(namespace, token)}:requests`, now, `${token}-${i}`);
  };
  const call = (headers) => fetch(gateway + ids('P1'), { headers });
  return { redis, namespace, calls, use, call };
}

const both = { 'x-riot-token': 'key-1', 'x-riot-token-2': 'key-2', 'x-arcane-alt-puuid': 'P2' };

test('picks key 1 when both keys are equally free', { skip }, async t => {
  const { call, calls } = await setup(t);
  const response = await call(both);
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('x-arcane-key-slot'), '1');
  assert.deepEqual(calls, [{ url: '/lol/match/v5/matches/by-puuid/P1/ids?start=0&count=1', token: 'key-1' }]);
});

test('moves to key 2, its PUUID and its token when key 1 is busier', { skip }, async t => {
  const { call, calls, use } = await setup(t);
  await use('key-1', 15);
  const response = await call(both);
  assert.equal(response.headers.get('x-arcane-key-slot'), '2');
  assert.deepEqual(calls, [{ url: '/lol/match/v5/matches/by-puuid/P2/ids?start=0&count=1', token: 'key-2' }]);
});

test('skips a key that Riot already limited', { skip }, async t => {
  const { call, redis, namespace } = await setup(t);
  await redis.set(`${credentialKey(namespace, 'key-1')}:cooldown`, '1', 'PX', 5000);
  const response = await call(both);
  assert.equal(response.headers.get('x-arcane-key-slot'), '2');
});

test('answers 429 when both keys are limited', { skip }, async t => {
  const { call, calls, redis, namespace } = await setup(t);
  for (const key of ['key-1', 'key-2']) await redis.set(`${credentialKey(namespace, key)}:cooldown`, '1', 'PX', 5000);
  const response = await call(both);
  assert.equal(response.status, 429);
  assert.equal(response.headers.get('retry-after'), '1');
  assert.equal(calls.length, 0);
});

test('leaves requests without the second key or PUUID alone', { skip }, async t => {
  const { call, calls, use } = await setup(t);
  await use('key-1', 15);
  const response = await call({ 'x-riot-token': 'key-1' });
  assert.equal(response.status, 200);
  assert.equal(response.headers.get('x-arcane-key-slot'), null);
  assert.equal(calls[0].token, 'key-1');
});

test('ignores a malformed second PUUID', { skip }, async t => {
  const { call, calls } = await setup(t);
  const response = await call({ ...both, 'x-arcane-alt-puuid': '../x' });
  assert.equal(response.status, 200);
  assert.equal(calls[0].token, 'key-1');
});

async function setupReserve(t, limits) {
  const redis = new Redis({ host: '127.0.0.1', port: Number(port), db: Number(process.env.ARCANE_TEST_REDIS_DATABASE ?? 13) });
  const namespace = `gw-test-${randomUUID()}`;
  t.after(async () => {
    const keys = await redis.keys(`${namespace}:*`);
    if (keys.length) await redis.del(keys);
    redis.disconnect();
  });
  const calls = [];
  const upstream = await listen(t, createServer((req, res) => {
    calls.push(req.headers['x-riot-token']);
    res.writeHead(200, { 'content-type': 'application/json' });
    res.end('[]');
  }));
  const selector = createLedgerReserver(redis, { namespace, ...limits });
  const gateway = await listen(t, createGateway({ upstream, selector, maxInflight: 100 }));
  return { calls, call: () => fetch(gateway + ids('P1'), { headers: both }) };
}

test('design 2 fills key 1 first, then key 2, then answers 429 and reports the reservation', { skip }, async t => {
  const { call, calls } = await setupReserve(t, { shortLimit: 3, longLimit: 100 });
  const slots = [];
  for (let i = 0; i < 7; i++) {
    const response = await call();
    slots.push([response.status, response.headers.get('x-arcane-key-slot'), response.headers.get('x-arcane-key-reserved')]);
    await response.text();
  }
  assert.deepEqual(slots, [
    [200, '1', '1'], [200, '1', '1'], [200, '1', '1'],
    [200, '2', '1'], [200, '2', '1'], [200, '2', '1'],
    [429, null, null],
  ]);
  assert.deepEqual(calls, ['key-1', 'key-1', 'key-1', 'key-2', 'key-2', 'key-2']);
});

test('design 2 never lets concurrent callers share the last free slot', { skip }, async t => {
  const { call, calls } = await setupReserve(t, { shortLimit: 5, longLimit: 100 });
  const statuses = await Promise.all(Array.from({ length: 60 }, async () => {
    const response = await call();
    await response.text();
    return response.status;
  }));
  assert.equal(statuses.filter(status => status === 200).length, 10);
  assert.equal(calls.filter(token => token === 'key-1').length, 5);
  assert.equal(calls.filter(token => token === 'key-2').length, 5);
});
