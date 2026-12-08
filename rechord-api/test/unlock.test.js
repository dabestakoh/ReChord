import assert from 'node:assert/strict';
import test from 'node:test';
import { createUnlockService, fingerprintCode, normaliseCode, parseCatalog } from '../lib/unlock.js';

const CODE_REUSABLE = '0123456789ABCDEF';
const FP_REUSABLE = '93f0d376f7578197c94218edd0a723b36c72f05da0413568b14fc130a43f091f';
const CODE_ONCE = 'ABCDEF0123456789';
const FP_ONCE = fingerprintCode(CODE_ONCE);
const CODE_OTHER = '9876543210FEDCBA';
const FP_OTHER = fingerprintCode(CODE_OTHER);

function fakeRedis() {
  const store = new Map();
  return {
    store,
    async setIfAbsent(key, value) {
      if (store.has(key)) return false;
      store.set(key, value);
      return true;
    },
    async get(key) {
      return store.get(key) ?? null;
    },
    async incrWithWindow(key) {
      const next = (store.get(key) ?? 0) + 1;
      store.set(key, next);
      return next;
    },
  };
}

test('fingerprintCode matches FeatureLockTest known vector', () => {
  assert.equal(fingerprintCode(normaliseCode('RC-0123-4567-89AB-CDEF')), FP_REUSABLE);
});

test('parseCatalog handles inline comments, reusable, and once entries', () => {
  const text = [
    '# rechord-unlock v1',
    '# header note',
    `${FP_REUSABLE} # close friends`,
    `${FP_ONCE} once # Jo`,
    'not-a-valid-line',
  ].join('\n');

  const entries = parseCatalog(text);
  assert.equal(entries.length, 2);
  assert.deepEqual(entries[0], { fingerprint: FP_REUSABLE, once: false });
  assert.deepEqual(entries[1], { fingerprint: FP_ONCE, once: true });
});

test('1-time code claims atomically for first device and rejects second device', async () => {
  const listText = `# rechord-unlock v1\n${FP_REUSABLE}\n${FP_ONCE} once # Jo\n`;
  const redis = fakeRedis();
  const svc = createUnlockService({ fetchList: async () => listText, redis });

  // Reusable works on multiple devices.
  assert.equal((await svc.redeem({ code: CODE_REUSABLE, deviceId: 'dev-1', ip: '1.1.1.1' })).status, 200);
  assert.equal((await svc.redeem({ code: CODE_REUSABLE, deviceId: 'dev-2', ip: '1.1.1.2' })).status, 200);

  // 1-time succeeds for first device, repeats for same device, rejects second device.
  const r1 = await svc.redeem({ code: CODE_ONCE, deviceId: 'dev-1', ip: '1.1.1.1' });
  assert.equal(r1.status, 200);
  assert.equal(r1.body.status, 'unlocked');

  const r1Again = await svc.redeem({ code: CODE_ONCE, deviceId: 'dev-1', ip: '1.1.1.1' });
  assert.equal(r1Again.status, 200);

  const r2 = await svc.redeem({ code: CODE_ONCE, deviceId: 'dev-2', ip: '1.1.1.2' });
  assert.equal(r2.status, 409);
  assert.equal(r2.body.status, 'already_used');

  // Verify respects ownership.
  assert.deepEqual((await svc.verify({ fingerprint: FP_ONCE, deviceId: 'dev-1', ip: '1.1.1.1' })).body, { valid: true });
  assert.deepEqual((await svc.verify({ fingerprint: FP_ONCE, deviceId: 'dev-2', ip: '1.1.1.2' })).body, { valid: false });
});

test('1-time code returns 503 when Redis is not configured', async () => {
  const svc = createUnlockService({
    fetchList: async () => `# rechord-unlock v1\n${FP_ONCE} once # Alice\n`,
    redis: null,
  });
  const res = await svc.redeem({ code: CODE_ONCE, deviceId: 'dev-1', ip: '1.1.1.1' });
  assert.equal(res.status, 503);
});

test('stale cache miss on verify returns 503 instead of revoking', async () => {
  let clock = 1_000_000;
  let shouldFail = false;
  const svc = createUnlockService({
    fetchList: async () => {
      if (shouldFail) throw new Error('github down');
      return `# rechord-unlock v1\n${FP_REUSABLE}\n`;
    },
    redis: fakeRedis(),
    now: () => clock,
  });
  assert.equal((await svc.verify({ fingerprint: FP_REUSABLE, deviceId: 'd1', ip: '1.1.1.1' })).body.valid, true);
  clock += 120_000;
  shouldFail = true;
  const res = await svc.verify({ fingerprint: FP_OTHER, deviceId: 'd1', ip: '1.1.1.1' });
  assert.equal(res.status, 503);
});

test('per-IP rate limit blocks excessive attempts', async () => {
  const svc = createUnlockService({
    fetchList: async () => `# rechord-unlock v1\n${FP_REUSABLE}\n`,
    redis: fakeRedis(),
    ratePerMinute: 2,
  });
  assert.equal((await svc.redeem({ code: CODE_REUSABLE, deviceId: 'd1', ip: '9.9.9.9' })).status, 200);
  assert.equal((await svc.redeem({ code: CODE_REUSABLE, deviceId: 'd1', ip: '9.9.9.9' })).status, 200);
  assert.equal((await svc.redeem({ code: CODE_REUSABLE, deviceId: 'd1', ip: '9.9.9.9' })).status, 429);
});
