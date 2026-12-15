import fs from 'node:fs';
import path from 'node:path';
import { loadDotEnv, readConfig } from './config.mjs';
import { openDatabase } from './db.mjs';

loadDotEnv();
const cfg = readConfig(process.env);
const db = await openDatabase({ databaseUrl: cfg.databaseUrl, dbPath: cfg.dbPath });
try {
  const dump = await db.exportAll();
  const outDir = path.resolve('./backups');
  fs.mkdirSync(outDir, { recursive: true });
  const stamp = new Date().toISOString().replace(/[:.]/g, '-');
  const outFile = path.join(outDir, `sapnas-kitchen-backup-${stamp}.json`);
  fs.writeFileSync(outFile, JSON.stringify(dump, null, 2), 'utf8');
  console.log('BACKUP_WRITTEN:', outFile);
} finally {
  await db.close();
}
