// Fallback for development hosts where Wrangler's UI cannot enumerate network
// interfaces. The actual Workers runtime and local D1 are still Miniflare.
import { Miniflare, convertV4MiniflareOptions } from 'miniflare';
import { unstable_splitSqlQuery } from 'wrangler';
import { readFile } from 'node:fs/promises';

const mf = new Miniflare(convertV4MiniflareOptions({
  name: 'shopping-list-local',
  modules: true,
  scriptPath: 'dist/index.js',
  compatibilityDate: '2026-12-23',
  d1Databases: { DB: 'shopping-list-local' },
  d1Persist: '.local-state/d1',
  bindings: { LOCAL_ONLY: 'true' },
  host: '127.0.0.1',
  port: 8787,
  telemetry: { enabled: false },
}));
try {
  const db = await mf.getD1Database('DB');
  const schema = await db.prepare("SELECT name FROM sqlite_master WHERE type='table' AND name='households'").first();
  if (!schema) {
    const migration = await readFile('migrations/0001_initial.sql', 'utf8');
    await db.batch(unstable_splitSqlQuery(migration).map(s => db.prepare(s)));
  }
  const url = await mf.ready;
  console.log('Local-only shopping list API ready at ' + url.origin);
  await new Promise(resolve => {
    process.once('SIGINT', resolve);
    process.once('SIGTERM', resolve);
  });
} finally { await mf.dispose(); }
