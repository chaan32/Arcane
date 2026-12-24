import { createHash, randomUUID } from 'node:crypto';
import { readFileSync } from 'node:fs';

const ROUTING = '{riot-match-asia}';

/** Same key layout as the worker's RiotMatchBudget and the backend's RiotCallBudget. */
export function credentialKey(namespace, token, routing = ROUTING) {
  return `${namespace}:${routing}:credential:${createHash('sha256').update(token).digest('hex')}`;
}

/**
 * Design 1: the gateway only READS the shared ledger to pick a key; the caller records the usage afterwards.
 * Reading and recording are separate steps, so callers that read at the same moment see the same "free" key.
 */
export function createLedgerSelector(redis, { namespace = 'arcane', shortLimit = 20, longLimit = 100 } = {}) {
  async function headroom(token, method) {
    const key = credentialKey(namespace, token);
    const [seconds, micros] = await redis.time();
    const now = Number(seconds) * 1000 + Math.floor(Number(micros) / 1000);
    const results = await redis.pipeline()
      .pttl(`${namespace}:${ROUTING}:cooldown`)
      .pttl(`${key}:cooldown`)
      .pttl(`${key}:cooldown:${method}`)
      .zcount(`${key}:requests`, `(${now - 1000}`, '+inf')
      .zcount(`${key}:requests`, `(${now - 120_000}`, '+inf')
      .exec();
    const [shared, application, byMethod, short, long] = results.map(([error, value]) => {
      if (error) throw error;
      return Number(value);
    });
    const fraction = Math.min((shortLimit - short) / shortLimit, (longLimit - long) / longLimit);
    return { blocked: Math.max(shared, application, byMethod) > 0 || fraction <= 0, fraction };
  }

  return {
    /** Returns 1 or 2: the slot of the credential with the most room (slot 1 on a tie), or 0 when both are full. */
    async choose([first, second], method) {
      const [a, b] = await Promise.all([headroom(first, method), headroom(second, method)]);
      if (a.blocked && b.blocked) return 0;
      if (a.blocked) return 2;
      if (b.blocked) return 1;
      return b.fraction > a.fraction ? 2 : 1;
    },
  };
}

/**
 * Design 2: choosing and reserving are ONE Lua call, the same script the worker uses. The first key with room is
 * charged in the same step it is chosen, so callers that arrive together can never share the last free slot.
 */
export function createLedgerReserver(redis, { namespace = 'arcane', shortLimit = 20, longLimit = 100 } = {}) {
  const script = readFileSync(new URL('./redis/riot-match-admit.lua', import.meta.url), 'utf8');
  redis.defineCommand('arcaneAdmit', { numberOfKeys: 7, lua: script });
  return {
    reserves: true,
    /** Returns 1 or 2 (already reserved on that key), or 0 when both keys are full. */
    async choose([first, second], method) {
      const keys = [`${namespace}:${ROUTING}:cooldown`];
      for (const token of [first, second]) {
        const key = credentialKey(namespace, token);
        keys.push(`${key}:cooldown`, `${key}:cooldown:${method}`, `${key}:requests`);
      }
      const [selected] = await redis.arcaneAdmit(...keys, String(shortLimit), String(longLimit), randomUUID());
      return Number(selected);
    },
  };
}
