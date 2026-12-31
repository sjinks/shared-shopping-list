import { writeFile } from 'node:fs/promises';

const databaseId = process.argv[2];
if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(databaseId ?? '') ||
    databaseId === '00000000-0000-0000-0000-000000000001') {
  throw new Error('Provide the ID of the dedicated pilot D1 database');
}

const configuration = {
  name: 'shared-shopping-list-pilot',
  main: 'src/index.ts',
  compatibility_date: '2026-12-23',
  workers_dev: true,
  preview_urls: false,
  d1_databases: [{
    binding: 'DB',
    database_name: 'shared-shopping-list-pilot',
    database_id: databaseId,
    migrations_dir: 'migrations',
  }],
  vars: { PILOT_MODE: 'true' },
  observability: { enabled: false },
};
await writeFile('wrangler.pilot.generated.json', JSON.stringify(configuration, null, 2) + '\n');
