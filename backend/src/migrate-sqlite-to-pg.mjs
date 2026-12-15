import fs from 'node:fs';
import path from 'node:path';
import { loadDotEnv, readConfig } from './config.mjs';
import { openDatabase } from './db.mjs';

const ORDERED_TABLES = [
  { name: 'kv_settings', conflict: 'key', serial: false },
  { name: 'menu_items', conflict: 'id', serial: true },
  { name: 'conversations', conflict: 'id', serial: true },
  { name: 'messages', conflict: 'id', serial: true },
  { name: 'orders', conflict: 'id', serial: true },
  { name: 'payment_records', conflict: 'id', serial: true },
  { name: 'takeover_incidents', conflict: 'id', serial: true },
  { name: 'owner_notifications', conflict: 'id', serial: true },
  { name: 'webhook_dedupe', conflict: 'dedupeKey', serial: false },
  { name: 'device_tokens', conflict: 'token', serial: false },
];

export async function migrateSqliteToPostgres({ dbPath, databaseUrl }) {
  if (!databaseUrl) throw new Error('DATABASE_URL is required to migrate to PostgreSQL.');
  if (!fs.existsSync(dbPath)) {
    return { skipped: true, reason: `SQLite file not found at ${dbPath}`, counts: {} };
  }

  const sqlite = await openDatabase({ dbPath });
  const pgDb = await openDatabase({ databaseUrl });
  const counts = {};

  try {
    for (const { name, conflict, serial } of ORDERED_TABLES) {
      const rows = await sqlite.all(`SELECT * FROM ${name}`);
      let migrated = 0;
      for (const row of rows) {
        const res = await pgDb.insert(name, row, { ignoreConflict: true, hasId: serial });
        if (res.inserted) migrated++;
      }
      if (serial) {
        await pgDb.run(
          `SELECT setval(pg_get_serial_sequence('${name}', 'id'), COALESCE((SELECT MAX(id) FROM ${name}), 1), (SELECT COUNT(*) > 0 FROM ${name}))`,
        );
      }
      const pgCount = (await pgDb.get(`SELECT COUNT(*) AS c FROM ${name}`))?.c ?? 0;
      counts[name] = { source: rows.length, inserted: migrated, targetTotal: Number(pgCount) };
    }
    return { skipped: false, counts };
  } finally {
    await sqlite.close();
    await pgDb.close();
  }
}

const isMain = process.argv[1] && import.meta.url.endsWith(process.argv[1].replace(/\\/g, '/').split('/').pop());
if (isMain) {
  loadDotEnv();
  const cfg = readConfig(process.env);
  const result = await migrateSqliteToPostgres({ dbPath: path.resolve(cfg.dbPath), databaseUrl: cfg.databaseUrl });
  console.log('MIGRATION_RESULT:', JSON.stringify(result, null, 2));
}
