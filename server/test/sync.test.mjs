import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { before, after, test } from 'node:test';
import { Miniflare, convertV4MiniflareOptions } from 'miniflare';
import { unstable_splitSqlQuery } from 'wrangler';

let mf, db;
let scope = 0;
before(async () => {
  mf = new Miniflare(convertV4MiniflareOptions({
    name: 'shopping-list-api-test',
    modules: true,
    scriptPath: 'dist/index.js',
    compatibilityDate: '2026-12-23',
    d1Databases: { DB: 'test-db' },
    bindings: { LOCAL_ONLY: 'true' },
    host: '127.0.0.1',
    telemetry: { enabled: false },
  }));
  db = await mf.getD1Database('DB');
  const migration = await readFile('migrations/0001_initial.sql', 'utf8');
  await db.batch(unstable_splitSqlQuery(migration).map(s => db.prepare(s)));
});
after(async () => { if (mf) await mf.dispose(); });

async function req(path, { method = 'GET', payload, token, status = 200, ip = '192.0.2.1', host = 'localhost' } = {}) {
  const headers = { 'CF-Connecting-IP': ip };
  if (token) headers.Authorization = 'Bearer ' + token;
  if (payload !== undefined) headers['Content-Type'] = 'application/json';
  const res = await mf.dispatchFetch('http://' + host + path, {
    method, headers, ...(payload === undefined ? {} : { body: JSON.stringify(payload) }),
  });
  const text = await res.text();
  assert.equal(res.status, status, text);
  assert.equal(res.headers.get('cache-control'), 'no-store');
  return text ? JSON.parse(text) : null;
}
async function makeHousehold() {
  const ip = '192.0.2.' + (++scope);
  return req('/v1/households', { method: 'POST', payload: { deviceName: 'Owner' }, status: 201, ip });
}
async function invite(owner) {
  return req('/v1/invites', { method: 'POST', payload: {}, token: owner.token, status: 201 });
}
async function join(inv, status = 201) {
  return req('/v1/join', { method: 'POST', payload: { deviceName: 'Member', inviteToken: inv.inviteToken }, status });
}
const pull = (device, after = 0, status = 200) => req('/v1/sync?after=' + after, { token: device.token, status });
const push = (device, mutations, after = 0, status = 200) =>
  req('/v1/sync', { method: 'POST', token: device.token, payload: { after, mutations }, status });
const createList = (listId = randomUUID(), name = 'Groceries') => ({ id: randomUUID(), type: 'list.create', listId, name });
const createItem = (listId, itemId = randomUUID()) => ({ id: randomUUID(), type: 'item.create', listId, itemId, name: 'Молоко', quantity: '2 л', note: 'без лактози', checked: false, position: 1000 });
const patch = (listId, itemId, fields) => ({ id: randomUUID(), type: 'item.patch', listId, itemId, patch: fields });

test('pairing, shared edits, cursor, exact replays and isolation', async () => {
  const a = await makeHousehold();
  assert.match(a.token, /^[a-f0-9]{64}$/);
  const inv = await invite(a);
  const b = await join(inv);
  assert.equal(a.householdId, b.householdId);
  assert.notEqual(a.token, b.token);
  assert.equal((await join(inv, 404)).error, 'invite_not_found');
  const list = createList();
  const item = createItem(list.listId);
  const first = await push(a, [list, item]);
  assert.equal(first.cursor, 2);
  assert.deepEqual(first.acks.map(a => a.status), ['applied', 'applied']);
  assert.deepEqual(first.changes.map(c => c.mutation), [list, item]);
  assert.deepEqual((await pull(b)).changes, first.changes);
  const bPatch = patch(list.listId, item.itemId, { checked: true });
  const aPatch = patch(list.listId, item.itemId, { quantity: '3 л' });
  const r = await push(b, [bPatch], 2);
  assert.equal(r.cursor, 3);
  const r2 = await push(a, [aPatch], 2);
  assert.equal(r2.cursor, 4);
  assert.deepEqual(r2.changes.map(c => c.mutation), [bPatch, aPatch]);
  assert.equal((await push(b, [bPatch], 4)).cursor, 4);
  assert.equal((await push(b, [bPatch], 4)).acks[0].status, 'applied');
  const state = await db.prepare('SELECT checked,quantity FROM items WHERE household_id=? AND id=?')
    .bind(a.householdId, item.itemId).first();
  assert.deepEqual(state, { checked: 1, quantity: '3 л' });
  // Reusing ID with changed content rolls back an earlier valid mutation in same batch.
  const another = createList();
  assert.equal((await push(a, [another, { ...aPatch, patch: { quantity: '4 л' } }], 4, 409)).error, 'mutation_id_conflict');
  assert.deepEqual((await pull(b, 4)).changes, []);
  const c = await makeHousehold();
  assert.deepEqual((await pull(c)).changes, []);
  assert.equal((await pull(c, 4, 409)).error, 'invalid_cursor');
  const rogue = await push(c, [patch(list.listId, item.itemId, { checked: false })]);
  assert.equal(rogue.acks[0].status, 'ignored');
  assert.deepEqual((await pull(a, 4)).changes, []);
  const storedToken = await db.prepare('SELECT token_hash FROM devices WHERE id=?').bind(a.deviceId).first();
  assert.notEqual(storedToken.token_hash, a.token);
  assert.match(storedToken.token_hash, /^[a-f0-9]{64}$/);
});

test('deletion is permanent, stale edits/creates ignored, valid subsequent ids work', async () => {
  const a = await makeHousehold(); const b = await join(await invite(a));
  const list = createList(), item = createItem(list.listId);
  await push(a, [list, item]);
  const del = { id: randomUUID(), type: 'item.delete', listId: list.listId, itemId: item.itemId };
  await push(a, [del], 2);
  const stale = await push(b, [patch(list.listId, item.itemId, { checked: false }), { ...item, id: randomUUID() }], 2);
  assert.deepEqual(stale.acks.map(a => a.status), ['ignored', 'ignored']);
  assert.deepEqual(stale.changes.map(c => c.mutation), [del]);
  const lateItem = createItem(list.listId);
  const earlyDelete = { id: randomUUID(), type: 'item.delete', listId: list.listId, itemId: lateItem.itemId };
  assert.equal((await push(b, [earlyDelete, lateItem], stale.cursor)).acks[1].status, 'ignored');
  const listDel = { id: randomUUID(), type: 'list.delete', listId: list.listId };
  const deleted = await push(a, [listDel, { ...list, id: randomUUID() }, createItem(list.listId)]);
  assert.deepEqual(deleted.acks.map(a => a.status), ['applied', 'ignored', 'ignored']);
  const visible = await db.prepare('SELECT count(*) AS n FROM items WHERE household_id=? AND deleted=0').bind(a.householdId).first();
  assert.equal(visible.n, 0);
  const fresh = createList();
  assert.deepEqual((await push(a, [fresh, createItem(fresh.listId)])).acks.map(a => a.status), ['applied', 'applied']);
});

test('pagination does not skip applied or ignored ops; later edits are ordered', async () => {
  const a = await makeHousehold();
  const list = createList();
  await push(a, [list]);
  const applied = Array.from({ length: 203 }, () => createItem(list.listId));
  for (let i = 0; i < applied.length; i += 80) await push(a, applied.slice(i, i + 80), 0);
  await push(a, [patch(list.listId, randomUUID(), { checked: true })]);
  const p1 = await pull(a);
  assert.equal(p1.hasMore, true); assert.equal(p1.changes.length, 200); assert.equal(p1.cursor, 200);
  const p2 = await pull(a, p1.cursor);
  assert.equal(p2.hasMore, false); assert.equal(p2.changes.length, 4); assert.equal(p2.cursor, 205);
  assert.equal(new Set([...p1.changes, ...p2.changes].map(x => x.mutation.id)).size, 204);
  assert.deepEqual((await pull(a, p2.cursor)).changes, []);
});

test('invites expire and are single-use with simultaneous requests; revoke/leave/purge', async () => {
  const a = await makeHousehold();
  const exp = await invite(a);
  await db.prepare('UPDATE invites SET expires_at=0 WHERE household_id=?').bind(a.householdId).run();
  assert.equal((await join(exp, 404)).error, 'invite_not_found');
  const inv = await invite(a);
  const attempts = await Promise.all([1, 2].map(async () => {
    const r = await mf.dispatchFetch('http://localhost/v1/join', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ deviceName: 'Member', inviteToken: inv.inviteToken }),
    });
    return { status: r.status, body: await r.json() };
  }));
  assert.deepEqual(attempts.map(a => a.status).sort(), [201,404]);
  const member = attempts.find(a => a.status === 201).body;
  await req('/v1/devices', { token: member.token, status: 403 });
  await req('/v1/invites', { method: 'POST', token: member.token, payload: {}, status: 403 });
  assert.equal((await req('/v1/devices', { token: a.token })).devices.length, 2);
  await req('/v1/devices/' + member.deviceId, { method: 'DELETE', token: a.token, status: 204 });
  await pull(member, 0, 401);
  const member2 = await join(await invite(a));
  await req('/v1/device', { method: 'DELETE', token: member2.token, status: 204 });
  await pull(member2, 0, 401);
  await req('/v1/device', { method: 'DELETE', token: a.token, status: 409 });
  const l = createList();
  await push(a, [l, createItem(l.listId)]);
  const pendingInvite = await invite(a);
  await req('/v1/household', { method: 'DELETE', token: a.token, status: 204 });
  await pull(a, 0, 401);
  await join(pendingInvite, 404);
  for (const table of ['devices','invites','lists','items','mutations']) {
    const row = await db.prepare('SELECT count(*) AS n FROM ' + table + ' WHERE household_id=?').bind(a.householdId).first();
    assert.equal(row.n, 0, table);
  }
});

test('validation and request limits', async () => {
  const a = await makeHousehold();
  await req('/v1/sync', { status: 401 });
  await req('/v1/health', { host: 'not-local.example', status: 503 });
  const l = createList();
  await push(a, [{ ...l, name: 'x'.repeat(121) }], 0, 400);
  await push(a, [{ ...l, unknown: true }], 0, 400);
  await push(a, [l, { ...l, name: 'Different' }], 0, 409);
  await push(a, Array.from({ length: 101 }, () => createList()), 0, 400);
  await push(a, [l, { ...createItem(l.listId), checked: 'true' }], 0, 400);
  assert.equal((await pull(a)).cursor, 0);
  await req('/v1/households', { method:'POST', payload: { deviceName: 'X'.repeat(140_000) }, ip: '192.0.2.250', status:413 });
  await db.prepare('UPDATE devices SET rate_window=?,rate_count=120 WHERE id=?')
    .bind(Math.floor(Date.now()/60_000), a.deviceId).run();
  await pull(a, 0, 429);
});

test('history ceiling is atomic and exact replay remains available', async () => {
  const a = await makeHousehold();
  const l = createList();
  await push(a, [l]);
  // Seed head count near the documented ceiling without sending 20K dummy ops.
  // The trigger guard runs against the same real D1 transaction as production.
  await db.prepare('UPDATE households SET mutation_count=19999 WHERE id=?').bind(a.householdId).run();
  const i = createItem(l.listId);
  const second = createItem(l.listId);
  assert.equal((await push(a, [i, second], 19999, 409)).error, 'history_limit');
  assert.equal((await db.prepare('SELECT count(*) AS n FROM items WHERE household_id=?').bind(a.householdId).first()).n, 0);
  const result = await push(a, [i], 19999);
  assert.equal(result.cursor, 20000);
  assert.equal((await push(a, [i], 20000)).acks[0].status, 'applied');
  assert.equal((await push(a, [second], 20000, 409)).error, 'history_limit');
  assert.equal((await pull(a, 20000)).cursor, 20000);
});
