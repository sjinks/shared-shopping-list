import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { randomBytes, randomUUID } from 'node:crypto';
import { test } from 'node:test';
import { Miniflare, convertV4MiniflareOptions } from 'miniflare';
import { unstable_splitSqlQuery } from 'wrangler';

const code = 'a'.repeat(64);
const secret = 'b'.repeat(64);
async function pilot(bindings, t) {
  const mf = new Miniflare(convertV4MiniflareOptions({
    name: 'pilot-test',
    modules: true,
    scriptPath: 'dist/index.js',
    compatibilityDate: '2026-12-23',
    d1Databases: { DB: 'pilot-db' },
    bindings,
    host: '127.0.0.1',
    telemetry: { enabled: false },
  }));
  t.after(() => mf.dispose());
  const db = await mf.getD1Database('DB');
  await db.batch(unstable_splitSqlQuery(await readFile('migrations/0001_initial.sql', 'utf8')).map(s => db.prepare(s)));
  let n = 1;
  const call = async (path, { method = 'GET', data, token, protocol = 'https' } = {}) => {
    const headers = { 'CF-Connecting-IP': '192.0.2.' + n++ };
    if (token) headers.Authorization = 'Bearer ' + token;
    if (data !== undefined) headers['Content-Type'] = 'application/json';
    return mf.dispatchFetch(protocol + '://pilot.example' + path, {
      method, headers, ...(data === undefined ? {} : { body: JSON.stringify(data) }),
    });
  };
  return { call, db };
}

test('pilot is fail-closed unless HTTPS and independent secrets are configured', async t => {
  for (const bindings of [
    { RATE_LIMIT_SECRET: secret, PILOT_ENROLLMENT_CODE: code },
    { PILOT_MODE: 'true', RATE_LIMIT_SECRET: secret },
    { PILOT_MODE: 'true', RATE_LIMIT_SECRET: code, PILOT_ENROLLMENT_CODE: code },
  ]) {
    const { call } = await pilot(bindings, t);
    assert.equal((await call('/v1/health')).status, 503);
  }

  const { call } = await pilot({ PILOT_MODE: 'true', RATE_LIMIT_SECRET: secret, PILOT_ENROLLMENT_CODE: code }, t);
  assert.equal((await call('/v1/health', { protocol: 'http' })).status, 400);
  assert.equal((await call('/v1/health')).status, 200);
});

test('pilot requires the enrollment code, admits exactly one household, and permits invited devices', async t => {
  const { call, db } = await pilot({ PILOT_MODE: 'true', RATE_LIMIT_SECRET: secret, PILOT_ENROLLMENT_CODE: code }, t);
  const create = (enrollmentCode, deviceToken = randomBytes(32).toString('hex')) => call('/v1/households', {
    method: 'POST', data: { deviceName: 'Owner', deviceToken, ...(enrollmentCode === undefined ? {} : { enrollmentCode }) },
  });
  assert.equal((await create(undefined)).status, 400);
  assert.equal((await create('c'.repeat(64))).status, 403);
  assert.equal(await db.prepare('SELECT COUNT(*) AS count FROM households').first('count'), 0);

  const ownerToken = randomBytes(32).toString('hex');
  const otherToken = randomBytes(32).toString('hex');
  const results = await Promise.all([create(code, ownerToken), create(code, otherToken)]);
  assert.deepEqual(results.map(r => r.status).sort(), [201, 409]);
  const owner = await results.find(r => r.status === 201).json();
  const replay = await create(code, owner.token);
  assert.equal(replay.status, 200);
  assert.deepEqual(await replay.json(), owner);
  const invitation = await (await call('/v1/invites', { method: 'POST', token: owner.token, data: {} })).json();
  const joinRequest = { deviceName: 'Shopper', inviteToken: invitation.inviteToken, deviceToken: randomBytes(32).toString('hex') };
  const join = await call('/v1/join', { method: 'POST', data: joinRequest });
  assert.equal(join.status, 201);
  const shopper = await join.json();
  assert.equal(shopper.householdId, owner.householdId);
  const retryJoin = await call('/v1/join', { method: 'POST', data: joinRequest });
  assert.equal(retryJoin.status, 200);
  assert.deepEqual(await retryJoin.json(), shopper);
  assert.equal((await call('/v1/join', { method: 'POST', data: {
    ...joinRequest, deviceToken: randomBytes(32).toString('hex'),
  } })).status, 404);
  const listId = randomUUID();
  assert.equal((await call('/v1/sync', { method: 'POST', token: owner.token,
    data: { after: 0, mutations: [{ id: randomUUID(), type: 'list.create', listId, name: 'Synthetic list' }] },
  })).status, 200);
  const read = await (await call('/v1/sync?after=0', { token: shopper.token })).json();
  assert.equal(read.changes[0].mutation.listId, listId);

  assert.equal((await call('/v1/household', { method: 'DELETE', token: owner.token })).status, 204);
  assert.equal((await call('/v1/sync?after=0', { token: shopper.token })).status, 401);
  assert.equal((await create(code)).status, 201);
});
