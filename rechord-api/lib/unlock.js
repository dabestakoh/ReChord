import { pbkdf2Sync, timingSafeEqual } from 'node:crypto';

export const LIST_HEADER = '# rechord-unlock v1';
const CODE_LENGTH = 16;
const CODE_PREFIX = 'RC';
const CODE_ALPHABET = /^[0-9A-HJ-NP-Z]{16}$/;
const PBKDF2_SALT = 'rechord-unlock-v1';
const PBKDF2_ITERATIONS = 100_000;
const HASH_HEX_LENGTH = 64;
const MAX_LIST_BYTES = 64 * 1024;
const MAX_BODY_BYTES = 16 * 1024;
const MAX_DEVICE_LEN = 128;
const CATALOG_TTL_MS = 60_000;
const MISS_COOLDOWN_MS = 10_000;
const DEFAULT_RATE_PER_MINUTE = 10;

export function normaliseCode(input) {
  if (typeof input !== 'string') return '';
  let out = '';
  for (const ch of input.toUpperCase()) {
    if (!/[A-Z0-9]/.test(ch)) continue;
    out += ch === 'I' || ch === 'L' ? '1' : ch === 'O' ? '0' : ch;
  }
  return out.length === CODE_LENGTH + CODE_PREFIX.length && out.startsWith(CODE_PREFIX)
    ? out.slice(CODE_PREFIX.length)
    : out;
}

export function isWellFormedCode(code) {
  return typeof code === 'string' && CODE_ALPHABET.test(code);
}

export function fingerprintCode(code) {
  return pbkdf2Sync(code, PBKDF2_SALT, PBKDF2_ITERATIONS, 32, 'sha256').toString('hex');
}

export function isValidFingerprint(fp) {
  return typeof fp === 'string' && fp.length === HASH_HEX_LENGTH && /^[0-9a-f]{64}$/.test(fp);
}

export function isValidDeviceId(id) {
  return typeof id === 'string' && id.length > 0 && id.length <= MAX_DEVICE_LEN && /^[\x21-\x7e]+$/.test(id);
}

/**
 * Parses a rechord-unlock v1 list.
 * Supports inline `# ...` comments on any line:
 *   <64-hex>               -> reusable
 *   <64-hex> once          -> 1-time
 *   <64-hex> once # Jo     -> 1-time (label ignored)
 */
export function parseCatalog(text) {
  if (typeof text !== 'string') return null;
  const rawLines = text.split(/\r?\n/);
  const firstNonEmpty = rawLines.map((l) => l.trim()).find((l) => l.length > 0);
  if (firstNonEmpty !== LIST_HEADER) return null;

  const byFingerprint = new Map();
  let seenHeader = false;
  for (const raw of rawLines) {
    const trimmed = raw.trim();
    if (!trimmed) continue;
    if (!seenHeader) {
      seenHeader = true;
      continue;
    }
    const stripped = trimmed.split('#', 1)[0].trim();
    if (!stripped) continue;
    const parts = stripped.split(/\s+/);
    if (parts.length < 1 || parts.length > 2) continue;
    const fp = parts[0].toLowerCase();
    if (!isValidFingerprint(fp)) continue;
    let once = false;
    if (parts.length === 2) {
      if (parts[1].toLowerCase() !== 'once') continue;
      once = true;
    }
    const existing = byFingerprint.get(fp);
    if (!existing || (once && !existing.once)) {
      byFingerprint.set(fp, { fingerprint: fp, once });
    }
  }
  return Array.from(byFingerprint.values());
}

export function findConstantTime(entries, wanted) {
  const wantBuf = Buffer.from(wanted, 'utf8');
  let matched = null;
  for (const entry of entries) {
    const entryBuf = Buffer.from(entry.fingerprint, 'utf8');
    if (entryBuf.length === wantBuf.length && timingSafeEqual(entryBuf, wantBuf)) {
      matched = entry;
    }
  }
  return matched;
}

/**
 * Minimal REST KV client (zero npm dependencies).
 */
export function createRedisClient(env = process.env, fetchImpl = fetch) {
  const baseUrl = (env.UPSTASH_REDIS_REST_URL || env.KV_REST_API_URL || '').trim().replace(/\/+$/, '');
  const token = (env.UPSTASH_REDIS_REST_TOKEN || env.KV_REST_API_TOKEN || '').trim();
  if (!baseUrl || !token) return null;

  async function command(...args) {
    const res = await fetchImpl(baseUrl, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify(args),
      signal: AbortSignal.timeout(8_000),
    });
    if (!res.ok) {
      throw new Error(`Redis HTTP ${res.status}`);
    }
    const data = await res.json();
    if (data && typeof data === 'object' && 'error' in data && data.error) {
      throw new Error(`Redis error: ${data.error}`);
    }
    return data?.result ?? null;
  }

  return {
    /** Atomic SET key value NX. Returns true if this caller won the claim. */
    async setIfAbsent(key, value) {
      const result = await command('SET', key, value, 'NX');
      return result === 'OK';
    },
    async get(key) {
      return command('GET', key);
    },
    /** Fixed-window per-minute counter. Returns current count. */
    async incrWithWindow(key, ttlSeconds) {
      const count = Number(await command('INCR', key));
      if (count === 1) {
        await command('EXPIRE', key, ttlSeconds);
      }
      return count;
    },
  };
}

export function createUnlockService({
  fetchList,
  redis,
  now = () => Date.now(),
  ratePerMinute = DEFAULT_RATE_PER_MINUTE,
}) {
  let cachedCatalog = null;
  let cachedAt = 0;
  let lastMissSync = 0;

  async function getCatalog(force) {
    if (!force && cachedCatalog !== null && now() - cachedAt < CATALOG_TTL_MS) {
      return { entries: cachedCatalog, stale: false };
    }
    try {
      const text = await fetchList();
      const parsed = parseCatalog(text);
      if (parsed === null) {
        if (cachedCatalog !== null && !force) return { entries: cachedCatalog, stale: true };
        return { entries: null, stale: false };
      }
      cachedCatalog = parsed;
      cachedAt = now();
      return { entries: parsed, stale: false };
    } catch {
      if (cachedCatalog !== null && !force) return { entries: cachedCatalog, stale: true };
      return { entries: null, stale: false };
    }
  }

  async function lookup(fp, refreshOnMiss) {
    const { entries, stale } = await getCatalog(false);
    if (entries === null) return { unavailable: true, entry: null };
    const found = findConstantTime(entries, fp);
    if (found) return { unavailable: false, entry: found };
    if (stale) return { unavailable: true, entry: null };
    if (!refreshOnMiss || now() - lastMissSync < MISS_COOLDOWN_MS) {
      return { unavailable: false, entry: null };
    }
    lastMissSync = now();
    const { entries: refreshed } = await getCatalog(true);
    if (refreshed === null) return { unavailable: false, entry: null };
    return { unavailable: false, entry: findConstantTime(refreshed, fp) };
  }

  async function allowRate(ip) {
    if (!redis || !ip || ratePerMinute <= 0) return true;
    const bucket = Math.floor(now() / 60_000);
    const key = `unlock:rl:${ip}:${bucket}`;
    const count = await redis.incrWithWindow(key, 65);
    return count <= ratePerMinute;
  }

  async function redeem({ code, deviceId, ip }) {
    const normalised = normaliseCode(code);
    const dev = typeof deviceId === 'string' ? deviceId.trim() : '';
    if (!isWellFormedCode(normalised) || !isValidDeviceId(dev)) {
      return { status: 400, body: { error: 'invalid_request', message: 'Invalid unlock code or device ID.' } };
    }
    try {
      if (!(await allowRate(ip))) {
        return { status: 429, body: { error: 'rate_limited', message: 'Too many unlock attempts. Please wait a moment.' } };
      }
    } catch {
      // Redis rate-limit error should not mask catalog checks; once codes still require Redis below.
    }

    const fp = fingerprintCode(normalised);
    const { unavailable, entry } = await lookup(fp, true);
    if (unavailable) {
      return { status: 503, body: { error: 'catalog_unavailable', message: 'Unlock list is temporarily unavailable.' } };
    }
    if (!entry) {
      return { status: 404, body: { status: 'wrong_code' } };
    }
    if (!entry.once) {
      return { status: 200, body: { status: 'unlocked' } };
    }
    if (!redis) {
      return { status: 503, body: { error: 'storage_unavailable', message: '1-time unlock storage is not configured.' } };
    }

    const claimKey = `unlock:claim:${fp}`;
    const payload = JSON.stringify({ device_id: dev, claimed_at: now() });
    try {
      const claimed = await redis.setIfAbsent(claimKey, payload);
      if (claimed) {
        return { status: 200, body: { status: 'unlocked' } };
      }
      const raw = await redis.get(claimKey);
      const existing = raw ? JSON.parse(raw) : null;
      if (existing && existing.device_id === dev) {
        return { status: 200, body: { status: 'unlocked' } };
      }
      return { status: 409, body: { status: 'already_used' } };
    } catch {
      return { status: 503, body: { error: 'storage_unavailable', message: 'Unlock storage is temporarily unavailable.' } };
    }
  }

  async function verify({ fingerprint, deviceId, ip }) {
    const fp = typeof fingerprint === 'string' ? fingerprint.trim().toLowerCase() : '';
    const dev = typeof deviceId === 'string' ? deviceId.trim() : '';
    if (!isValidFingerprint(fp) || !isValidDeviceId(dev)) {
      return { status: 400, body: { error: 'invalid_request', message: 'Invalid unlock fingerprint or device ID.' } };
    }
    try {
      if (!(await allowRate(ip))) {
        return { status: 429, body: { error: 'rate_limited', message: 'Too many requests.' } };
      }
    } catch {
      // Fall through; once verification requires Redis below.
    }

    const { unavailable, entry } = await lookup(fp, false);
    if (unavailable) {
      return { status: 503, body: { error: 'catalog_unavailable', message: 'Unlock list is temporarily unavailable.' } };
    }
    if (!entry) {
      return { status: 200, body: { valid: false } };
    }
    if (!entry.once) {
      return { status: 200, body: { valid: true } };
    }
    if (!redis) {
      return { status: 503, body: { error: 'storage_unavailable', message: '1-time unlock storage is not configured.' } };
    }

    try {
      const raw = await redis.get(`unlock:claim:${fp}`);
      const existing = raw ? JSON.parse(raw) : null;
      return { status: 200, body: { valid: Boolean(existing && existing.device_id === dev) } };
    } catch {
      return { status: 503, body: { error: 'storage_unavailable', message: 'Unlock storage is temporarily unavailable.' } };
    }
  }

  return { redeem, verify };
}

function createListFetcher(rawUrl) {
  const trimmed = (rawUrl || '').trim();
  if (!trimmed) return null;
  let parsed;
  try {
    parsed = new URL(trimmed);
  } catch {
    return null;
  }
  if (parsed.protocol !== 'https:' || !parsed.host || parsed.username || parsed.password || parsed.hash) {
    return null;
  }
  const target = parsed.toString();
  return async () => {
    const res = await fetch(target, {
      method: 'GET',
      redirect: 'error',
      signal: AbortSignal.timeout(8_000),
    });
    if (!res.ok) throw new Error(`Unlock list HTTP ${res.status}`);
    const text = await res.text();
    if (Buffer.byteLength(text, 'utf8') > MAX_LIST_BYTES) {
      throw new Error('Unlock list too large');
    }
    return text;
  };
}

let defaultService = null;
let defaultConfigured = false;
let defaultConfigError = false;

function getDefaultService() {
  if (defaultService || defaultConfigError) {
    return { service: defaultService, configured: defaultConfigured, configError: defaultConfigError };
  }
  const rawUrl = (process.env.UNLOCK_LIST_URL || '').trim();
  if (!rawUrl) {
    defaultConfigured = false;
    return { service: null, configured: false, configError: false };
  }
  defaultConfigured = true;
  const fetchList = createListFetcher(rawUrl);
  if (!fetchList) {
    defaultConfigError = true;
    return { service: null, configured: true, configError: true };
  }
  const rate = Number.parseInt(process.env.UNLOCK_RATE_PER_MINUTE || '', 10);
  defaultService = createUnlockService({
    fetchList,
    redis: createRedisClient(process.env),
    ratePerMinute: Number.isFinite(rate) && rate > 0 ? rate : DEFAULT_RATE_PER_MINUTE,
  });
  return { service: defaultService, configured: true, configError: false };
}

export function clientIp(req) {
  const fwd = req.headers?.['x-forwarded-for'];
  if (typeof fwd === 'string' && fwd.trim()) {
    return fwd.split(',')[0].trim();
  }
  const real = req.headers?.['x-real-ip'];
  if (typeof real === 'string' && real.trim()) return real.trim();
  return req.socket?.remoteAddress || '';
}

export async function readJsonBody(req) {
  let body;
  try {
    body = req.body;
  } catch {
    return { ok: false, status: 422, error: 'invalid_json' };
  }
  if (body && typeof body === 'object' && !Buffer.isBuffer(body)) {
    return { ok: true, value: body };
  }
  if (typeof body === 'string') {
    if (Buffer.byteLength(body, 'utf8') > MAX_BODY_BYTES) {
      return { ok: false, status: 413, error: 'request_too_large' };
    }
    try {
      return { ok: true, value: JSON.parse(body) };
    } catch {
      return { ok: false, status: 422, error: 'invalid_json' };
    }
  }
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
    total += buf.length;
    if (total > MAX_BODY_BYTES) {
      return { ok: false, status: 413, error: 'request_too_large' };
    }
    chunks.push(buf);
  }
  try {
    return { ok: true, value: JSON.parse(Buffer.concat(chunks).toString('utf8')) };
  } catch {
    return { ok: false, status: 422, error: 'invalid_json' };
  }
}

export function sendJson(res, status, body) {
  res.setHeader('Content-Type', 'application/json; charset=utf-8');
  res.setHeader('Cache-Control', 'no-store');
  res.status(status).send(JSON.stringify(body));
}

export async function handleUnlockEndpoint(req, res, action) {
  if (req.method !== 'POST') {
    res.setHeader('Allow', 'POST');
    sendJson(res, 405, { error: 'method_not_allowed', message: 'Use POST.' });
    return;
  }
  const { service, configured, configError } = getDefaultService();
  if (!service) {
    if (configError || configured) {
      sendJson(res, 503, { error: 'unlock_unavailable', message: 'Unlock service is misconfigured.' });
    } else {
      sendJson(res, 501, { error: 'unlock_not_configured', message: 'Unlock service is not configured.' });
    }
    return;
  }
  const parsed = await readJsonBody(req);
  if (!parsed.ok) {
    sendJson(res, parsed.status, { error: parsed.error, message: 'Invalid JSON request body.' });
    return;
  }
  const result = await service[action]({
    code: parsed.value?.code,
    fingerprint: parsed.value?.fingerprint,
    deviceId: parsed.value?.device_id,
    ip: clientIp(req),
  });
  sendJson(res, result.status, result.body);
}
