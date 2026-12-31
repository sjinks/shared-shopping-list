interface Env {
  DB: D1Database;
  LOCAL_ONLY?: string;
  RATE_LIMIT_SECRET?: string;
  PILOT_MODE?: string;
  PILOT_ENROLLMENT_CODE?: string;
}

type JsonObject = Record<string, unknown>;
type Role = 'owner' | 'member';
type Device = { id: string; household_id: string; role: Role; name: string };
type ItemFields = { name: string; quantity: string; note: string; checked: boolean; position: number };
type Mutation =
  | { id: string; type: 'list.create'; listId: string; name: string }
  | { id: string; type: 'list.patch'; listId: string; patch: { name: string } }
  | { id: string; type: 'list.delete'; listId: string }
  | ({ id: string; type: 'item.create'; listId: string; itemId: string } & ItemFields)
  | { id: string; type: 'item.patch'; listId: string; itemId: string; patch: Partial<ItemFields> }
  | { id: string; type: 'item.delete'; listId: string; itemId: string };

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const TOKEN = /^[0-9a-f]{64}$/;
const MAX_BODY = 128 * 1024;
const PAGE_SIZE = 200;
const MINUTE_MS = 60_000;
const HOUR_MS = 60 * MINUTE_MS;
const MAX_DEVICES = 10;
const MAX_INVITES = 5;
const textEncoder = new TextEncoder();

class ApiError extends Error {
  constructor(readonly status: number, readonly code: string) { super(code); }
}
const invalid = (): never => { throw new ApiError(400, 'invalid_request'); };

function json(value: unknown, status = 200): Response {
  return Response.json(value, {
    status, headers: {
      'Cache-Control': 'no-store',
      'X-Content-Type-Options': 'nosniff',
      ...(status === 429 ? { 'Retry-After': '60' } : {}),
    },
  });
}
function noContent(): Response {
  return new Response(null, { status: 204, headers: { 'Cache-Control': 'no-store' } });
}
function obj(value: unknown): JsonObject {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return invalid();
  return value as JsonObject;
}
function keys(value: JsonObject, expected: readonly string[]): void {
  if (Object.keys(value).length !== expected.length || expected.some(k => !Object.hasOwn(value, k))) invalid();
}
function str(value: unknown, min: number, max: number): string {
  if (typeof value !== 'string' || value.length < min || value.length > max || (min > 0 && !value.trim())) return invalid();
  // Disallow lone UTF-16 surrogates and ASCII control characters, except tab/newline in note.
  if (/[\uD800-\uDFFF]/u.test(value) || /[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f]/.test(value)) return invalid();
  return value;
}
function uuid(value: unknown): string {
  if (typeof value !== 'string' || !UUID.test(value)) return invalid();
  return value;
}
function token(value: unknown): string {
  if (typeof value !== 'string' || !TOKEN.test(value)) return invalid();
  return value;
}
function cursor(value: unknown): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 0) return invalid();
  return value;
}
function position(value: unknown): number {
  if (typeof value !== 'number' || !Number.isInteger(value) || Math.abs(value) > 1e9) return invalid();
  return value;
}
function checked(value: unknown): boolean {
  if (typeof value !== 'boolean') return invalid();
  return value;
}
function mutation(value: unknown): Mutation {
  const m = obj(value);
  const id = uuid(m.id);
  const listId = uuid(m.listId);
  switch (m.type) {
    case 'list.create':
      keys(m, ['id', 'type', 'listId', 'name']);
      return { id, type: m.type, listId, name: str(m.name, 1, 120) };
    case 'list.patch': {
      keys(m, ['id', 'type', 'listId', 'patch']);
      const p = obj(m.patch); keys(p, ['name']);
      return { id, type: m.type, listId, patch: { name: str(p.name, 1, 120) } };
    }
    case 'list.delete':
      keys(m, ['id', 'type', 'listId']);
      return { id, type: m.type, listId };
    case 'item.create':
      keys(m, ['id', 'type', 'listId', 'itemId', 'name', 'quantity', 'note', 'checked', 'position']);
      return {
        id, type: m.type, listId, itemId: uuid(m.itemId),
        name: str(m.name, 1, 120), quantity: str(m.quantity, 0, 40), note: str(m.note, 0, 240),
        checked: checked(m.checked), position: position(m.position),
      };
    case 'item.patch': {
      keys(m, ['id', 'type', 'listId', 'itemId', 'patch']);
      const p = obj(m.patch); const patch: Partial<ItemFields> = {};
      if (!Object.keys(p).length) return invalid();
      // Canonical order, so equivalent JSON with different input key order can be safely retried.
      if (Object.hasOwn(p, 'name')) patch.name = str(p.name, 1, 120);
      if (Object.hasOwn(p, 'quantity')) patch.quantity = str(p.quantity, 0, 40);
      if (Object.hasOwn(p, 'note')) patch.note = str(p.note, 0, 240);
      if (Object.hasOwn(p, 'checked')) patch.checked = checked(p.checked);
      if (Object.hasOwn(p, 'position')) patch.position = position(p.position);
      keys(p, Object.keys(patch));
      return { id, type: m.type, listId, itemId: uuid(m.itemId), patch };
    }
    case 'item.delete':
      keys(m, ['id', 'type', 'listId', 'itemId']);
      return { id, type: m.type, listId, itemId: uuid(m.itemId) };
    default: return invalid();
  }
}
async function body(request: Request): Promise<JsonObject> {
  if (request.headers.get('Content-Type')?.split(';')[0]?.trim().toLowerCase() !== 'application/json') return invalid();
  const length = request.headers.get('Content-Length');
  if (length && Number(length) > MAX_BODY) throw new ApiError(413, 'body_too_large');
  const reader = request.body?.getReader();
  if (!reader) return invalid();
  const chunks: Uint8Array[] = []; let count = 0;
  try {
    for (;;) {
      const chunk = await reader.read();
      if (chunk.done) break;
      count += chunk.value.byteLength;
      if (count > MAX_BODY) { await reader.cancel(); throw new ApiError(413, 'body_too_large'); }
      chunks.push(chunk.value);
    }
    const bytes = new Uint8Array(count);
    let offset = 0;
    for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
    return obj(JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(bytes)));
  } catch (e) { if (e instanceof ApiError) throw e; return invalid(); }
  finally { reader.releaseLock(); }
}

function hex(bytes: Uint8Array): string { return Array.from(bytes, b => b.toString(16).padStart(2, '0')).join(''); }
function randomToken(): string { return hex(crypto.getRandomValues(new Uint8Array(32))); }
async function hash(input: string): Promise<string> {
  return hex(new Uint8Array(await crypto.subtle.digest('SHA-256', textEncoder.encode(input))));
}
async function pairingKey(env: Env, request: Request, scope: string): Promise<string> {
  const ip = request.headers.get('CF-Connecting-IP') || 'local';
  // Production requires a secret configured separately; local key is for test data only.
  const secret = env.RATE_LIMIT_SECRET || (env.LOCAL_ONLY === 'true' ? 'local-development-only' : '');
  if (!secret) throw new ApiError(503, 'not_configured');
  const key = await crypto.subtle.importKey('raw', textEncoder.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return hex(new Uint8Array(await crypto.subtle.sign('HMAC', key, textEncoder.encode(scope + ':' + ip))));
}
async function pairRate(env: Env, request: Request, scope: string, max: number): Promise<void> {
  const key = await pairingKey(env, request, scope);
  const window = Math.floor(Date.now() / HOUR_MS);
  const result = await env.DB.prepare(`INSERT INTO pairing_limits(key,window,count) VALUES(?,?,1)
    ON CONFLICT(key) DO UPDATE SET window=excluded.window,count=CASE WHEN pairing_limits.window=excluded.window
      THEN pairing_limits.count+1 ELSE 1 END WHERE pairing_limits.window<>excluded.window OR pairing_limits.count<?`)
    .bind(key, window, max).run();
  if (!result.meta.changes) throw new ApiError(429, 'rate_limited');
  // Only pairing endpoints create these records; delete expired pseudonymous rate keys.
  await env.DB.prepare('DELETE FROM pairing_limits WHERE window<?').bind(window - 1).run();
}
async function authenticate(env: Env, request: Request): Promise<Device> {
  const auth = request.headers.get('Authorization');
  if (!auth || !/^Bearer [0-9a-f]{64}$/.test(auth)) throw new ApiError(401, 'unauthorized');
  const device = await env.DB.prepare('SELECT id,household_id,role,name FROM devices WHERE token_hash=?')
    .bind(await hash(auth.slice(7))).first<Device>();
  if (!device) {
    await pairRate(env, request, 'failed-auth', 300);
    throw new ApiError(401, 'unauthorized');
  }
  const window = Math.floor(Date.now() / MINUTE_MS);
  const rate = await env.DB.prepare(`UPDATE devices SET rate_window=?,rate_count=CASE WHEN rate_window=? THEN rate_count+1 ELSE 1 END
    WHERE id=? AND (rate_window<>? OR rate_count<120)`).bind(window, window, device.id, window).run();
  if (!rate.meta.changes) throw new ApiError(429, 'rate_limited');
  return device;
}
function owner(device: Device): void { if (device.role !== 'owner') throw new ApiError(403, 'forbidden'); }
async function pairedDevice(env: Env, rawToken: string, role: Role): Promise<Response | null> {
  const device = await env.DB.prepare('SELECT id,household_id FROM devices WHERE token_hash=? AND role=?')
    .bind(await hash(rawToken), role).first<{ id: string; household_id: string }>();
  return device ? json({ householdId: device.household_id, deviceId: device.id, token: rawToken, role }) : null;
}
async function createHousehold(env: Env, request: Request): Promise<Response> {
  await pairRate(env, request, 'create', 5);
  const data = await body(request);
  const local = env.LOCAL_ONLY === 'true';
  if (local) {
    keys(data, ['deviceName']);
  } else {
    keys(data, ['deviceName', 'enrollmentCode', 'deviceToken']);
    const provided = token(data.enrollmentCode);
    const expected = env.PILOT_ENROLLMENT_CODE!;
    // Cloudflare extends SubtleCrypto; the bundled DOM type omits the method.
    const subtle = crypto.subtle as SubtleCrypto & { timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean };
    if (!subtle.timingSafeEqual(textEncoder.encode(provided), textEncoder.encode(expected))) {
      throw new ApiError(403, 'enrollment_denied');
    }
  }
  const name = str(data.deviceName, 1, 80);
  const rawToken = local ? randomToken() : token(data.deviceToken);
  if (!local) {
    const previous = await pairedDevice(env, rawToken, 'owner');
    if (previous) return previous;
  }
  const householdId = crypto.randomUUID(), deviceId = crypto.randomUUID();
  const results = await env.DB.batch([
    env.DB.prepare('INSERT INTO households(id) SELECT ? WHERE ?=1 OR NOT EXISTS (SELECT 1 FROM households)')
      .bind(householdId, local ? 1 : 0),
    env.DB.prepare(`INSERT INTO devices(id,household_id,token_hash,name,role)
      SELECT ?,id,?,?,'owner' FROM households WHERE id=?`)
      .bind(deviceId, await hash(rawToken), name, householdId),
  ]);
  if (!results[0]?.meta.changes) {
    const previous = await pairedDevice(env, rawToken, 'owner');
    if (previous) return previous;
    throw new ApiError(409, 'pilot_household_exists');
  }
  return json({ householdId, deviceId, token: rawToken, role: 'owner' }, 201);
}
async function createInvite(env: Env, request: Request, device: Device): Promise<Response> {
  owner(device);
  const data = await body(request); keys(data, []);
  const inviteToken = randomToken(), now = Date.now(), expiresAt = now + 15 * MINUTE_MS;
  const results = await env.DB.batch([
    env.DB.prepare('DELETE FROM invites WHERE household_id=? AND expires_at<=?').bind(device.household_id, now),
    env.DB.prepare(`INSERT INTO invites(token_hash,household_id,expires_at)
      SELECT ?,household_id,? FROM devices WHERE id=? AND role='owner'
        AND (SELECT count(*) FROM invites WHERE household_id=devices.household_id)<?
        AND (SELECT count(*) FROM devices d WHERE d.household_id=devices.household_id)<?`)
      .bind(await hash(inviteToken), expiresAt, device.id, MAX_INVITES, MAX_DEVICES),
  ]);
  if (!results[1]?.meta.changes) throw new ApiError(409, 'pairing_limit');
  return json({ inviteToken, expiresAt: new Date(expiresAt).toISOString() }, 201);
}
async function join(env: Env, request: Request): Promise<Response> {
  await pairRate(env, request, 'join', 60);
  const data = await body(request);
  const local = env.LOCAL_ONLY === 'true';
  keys(data, local ? ['deviceName', 'inviteToken'] : ['deviceName', 'inviteToken', 'deviceToken']);
  const name = str(data.deviceName, 1, 80);
  const inviteHash = await hash(token(data.inviteToken));
  const rawToken = local ? randomToken() : token(data.deviceToken);
  if (!local) {
    const previous = await pairedDevice(env, rawToken, 'member');
    if (previous) return previous;
  }
  const deviceId = crypto.randomUUID();
  const now = Date.now();
  // Both writes and returned household ID are in one atomic D1 batch. A second
  // concurrent join cannot insert after the first consumed the invite.
  const result = await env.DB.batch([
    env.DB.prepare(`INSERT INTO devices(id,household_id,token_hash,name,role)
      SELECT ?,household_id,?,?,'member' FROM invites WHERE token_hash=? AND expires_at>?
      AND (SELECT count(*) FROM devices WHERE household_id=invites.household_id)<?`)
      .bind(deviceId, await hash(rawToken), name, inviteHash, now, MAX_DEVICES),
    env.DB.prepare('DELETE FROM invites WHERE token_hash=? AND EXISTS (SELECT 1 FROM devices WHERE id=?)')
      .bind(inviteHash, deviceId),
    env.DB.prepare('SELECT household_id FROM devices WHERE id=?').bind(deviceId),
  ]);
  const row = result[2]?.results[0] as { household_id: string } | undefined;
  if (!row) {
    if (!local) {
      const previous = await pairedDevice(env, rawToken, 'member');
      if (previous) return previous;
    }
    throw new ApiError(404, 'invite_not_found');
  }
  return json({ householdId: row.household_id, deviceId, token: rawToken, role: 'member' }, 201);
}

type ChangeRow = { seq: number; payload: string };
type AckRow = { id: string; applied: number };
async function sync(env: Env, request: Request, device: Device, url: URL): Promise<Response> {
  let after: number; let mutations: Mutation[] = [];
  if (request.method === 'GET') {
    const raw = url.searchParams.get('after') ?? '0';
    if (!/^\d+$/.test(raw)) return invalid();
    after = cursor(Number(raw));
  } else {
    const data = await body(request); keys(data, ['after', 'mutations']); after = cursor(data.after);
    if (!Array.isArray(data.mutations) || data.mutations.length > 100) return invalid();
    mutations = data.mutations.map(mutation);
    const ids = new Map<string, string>();
    for (const m of mutations) {
      const serialized = JSON.stringify(m), previous = ids.get(m.id);
      if (previous && previous !== serialized) throw new ApiError(409, 'mutation_id_conflict');
      ids.set(m.id, serialized);
    }
    // Deduplicate exact repeated IDs inside one submitted batch.
    mutations = [...ids.values()].map(value => JSON.parse(value) as Mutation);
  }
  const sql = env.DB;
  // Cursor from another household or a corrupt client can't silently skip future deltas.
  const check = await sql.prepare(`SELECT h.mutation_count FROM households h JOIN devices d ON d.household_id=h.id
    WHERE d.id=? AND h.id=?`).bind(device.id, device.household_id).first<{ mutation_count: number }>();
  if (!check) throw new ApiError(401, 'unauthorized');
  if (after > check.mutation_count) throw new ApiError(409, 'invalid_cursor');
  const statements: D1PreparedStatement[] = mutations.map(m => sql.prepare(`INSERT INTO mutations(household_id,seq,id,payload)
      SELECT id,mutation_count+1,?,? FROM households WHERE id=?
        AND EXISTS(SELECT 1 FROM devices WHERE id=? AND household_id=households.id)
      ON CONFLICT(household_id,id) DO NOTHING`)
      .bind(m.id, JSON.stringify(m), device.household_id, device.id));
  const changedIndex = statements.length;
  statements.push(sql.prepare(`SELECT seq,payload FROM mutations WHERE household_id=? AND applied=1 AND seq>?
    AND EXISTS(SELECT 1 FROM devices WHERE id=? AND household_id=mutations.household_id)
    ORDER BY seq LIMIT ?`).bind(device.household_id, after, device.id, PAGE_SIZE + 1));
  // Advance across ignored ops too, but only when no more visible changes remain.
  statements.push(sql.prepare(`SELECT h.mutation_count FROM households h JOIN devices d ON d.household_id=h.id
    WHERE d.id=? AND h.id=?`).bind(device.id, device.household_id));
  if (mutations.length) statements.push(sql.prepare(`SELECT m.id,m.applied FROM json_each(?) j
    JOIN mutations m ON m.id=j.value AND m.household_id=?
    WHERE EXISTS(SELECT 1 FROM devices WHERE id=? AND household_id=m.household_id)
    ORDER BY CAST(j.key AS INTEGER)`).bind(JSON.stringify(mutations.map(m => m.id)), device.household_id, device.id));
  const results = await sql.batch(statements);
  const head = results[changedIndex + 1]?.results[0] as { mutation_count: number } | undefined;
  if (!head) throw new ApiError(401, 'unauthorized');
  const rows = (results[changedIndex]?.results ?? []) as ChangeRow[];
  const hasMore = rows.length > PAGE_SIZE;
  const page = rows.slice(0, PAGE_SIZE);
  const changes = page.map(r => ({ cursor: r.seq, mutation: JSON.parse(r.payload) as Mutation }));
  const resultCursor = hasMore ? page[page.length - 1]!.seq : head.mutation_count;
  const acks = ((results[changedIndex + 2]?.results ?? []) as AckRow[])
    .map(r => ({ id: r.id, status: r.applied ? 'applied' : 'ignored' }));
  return json({ cursor: resultCursor, hasMore, changes, acks });
}
async function listDevices(env: Env, device: Device): Promise<Response> {
  owner(device);
  const result = await env.DB.prepare(`SELECT id AS deviceId,name AS deviceName,role FROM devices
    WHERE household_id=? AND EXISTS(SELECT 1 FROM devices WHERE id=? AND role='owner')
    ORDER BY role DESC,id`).bind(device.household_id, device.id).all();
  return json({ devices: result.results });
}
async function revoke(env: Env, device: Device, target: string): Promise<Response> {
  owner(device); uuid(target);
  const result = await env.DB.prepare(`DELETE FROM devices WHERE id=? AND household_id=? AND role='member'
    AND EXISTS(SELECT 1 FROM devices WHERE id=? AND role='owner')`)
    .bind(target, device.household_id, device.id).run();
  if (!result.meta.changes) throw new ApiError(404, 'device_not_found');
  return noContent();
}
async function leave(env: Env, device: Device): Promise<Response> {
  if (device.role === 'owner') throw new ApiError(409, 'owner_must_delete_household');
  await env.DB.prepare("DELETE FROM devices WHERE id=? AND role='member'").bind(device.id).run();
  return noContent();
}
async function deleteHousehold(env: Env, device: Device): Promise<Response> {
  owner(device);
  await env.DB.prepare(`DELETE FROM households WHERE id=?
    AND EXISTS(SELECT 1 FROM devices WHERE id=? AND household_id=households.id AND role='owner')`)
    .bind(device.household_id, device.id).run();
  return noContent();
}
export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    try {
      const url = new URL(request.url);
      // The checked-in configuration is intentionally usable only by a local test.
      // Deployment requires a deliberate configuration and secret change.
      if (env.LOCAL_ONLY === 'true' && !['127.0.0.1', 'localhost', '[::1]', '10.0.2.2'].includes(url.hostname)) {
        throw new ApiError(503, 'local_only');
      }
      if (env.LOCAL_ONLY !== 'true' && (
        env.PILOT_MODE !== 'true' || !TOKEN.test(env.RATE_LIMIT_SECRET ?? '') ||
        !TOKEN.test(env.PILOT_ENROLLMENT_CODE ?? '') ||
        env.RATE_LIMIT_SECRET === env.PILOT_ENROLLMENT_CODE
      )) throw new ApiError(503, 'not_configured');
      if (env.LOCAL_ONLY !== 'true' && url.protocol !== 'https:') throw new ApiError(400, 'https_required');
      const path = url.pathname, method = request.method;
      if (path === '/v1/health' && method === 'GET') return json({ ok: true });
      if (path === '/v1/households' && method === 'POST') return await createHousehold(env, request);
      if (path === '/v1/join' && method === 'POST') return await join(env, request);
      const device = await authenticate(env, request);
      if (path === '/v1/invites' && method === 'POST') return await createInvite(env, request, device);
      if (path === '/v1/sync' && (method === 'POST' || method === 'GET')) return await sync(env, request, device, url);
      if (path === '/v1/devices' && method === 'GET') return await listDevices(env, device);
      if (path.startsWith('/v1/devices/') && method === 'DELETE') return await revoke(env, device, path.slice('/v1/devices/'.length));
      if (path === '/v1/device' && method === 'DELETE') return await leave(env, device);
      if (path === '/v1/household' && method === 'DELETE') return await deleteHousehold(env, device);
      throw new ApiError(404, 'not_found');
    } catch (e) {
      if (e instanceof ApiError) return json({ error: e.code }, e.status);
      // D1 may include bound values in an error. Never echo/log the error object.
      if (e instanceof Error && e.message.includes('mutation_id_conflict')) return json({ error: 'mutation_id_conflict' }, 409);
      if (e instanceof Error && e.message.includes('history_limit')) return json({ error: 'history_limit' }, 409);
      return json({ error: 'temporarily_unavailable' }, 503);
    }
  },
} satisfies ExportedHandler<Env>;
