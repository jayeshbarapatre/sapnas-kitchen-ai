import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import pg from 'pg';
import { createAppServer } from '../src/server.mjs';
import { migrateSqliteToPostgres } from '../src/migrate-sqlite-to-pg.mjs';

const TEST_PG_URL = process.env.TEST_DATABASE_URL || '';

function signMeta(bodyStr, secret) {
  return 'sha256=' + crypto.createHmac('sha256', secret).update(Buffer.from(bodyStr, 'utf8')).digest('hex');
}
function signPayment(bodyStr, secret) {
  return crypto.createHmac('sha256', secret).update(Buffer.from(bodyStr, 'utf8')).digest('hex');
}

async function resetPgSchema(url) {
  const pool = new pg.Pool({ connectionString: url, ssl: false });
  await pool.query('DROP SCHEMA public CASCADE; CREATE SCHEMA public;');
  await pool.end();
}

test('Real PostgreSQL: SQLite migration, persistence across restarts, sequences & full E2E webhooks', { skip: !TEST_PG_URL && 'Set TEST_DATABASE_URL to run live PostgreSQL tests' }, async () => {
  await resetPgSchema(TEST_PG_URL);
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-pg-e2e-'));
  const sqlitePath = path.join(tmpDir, 'legacy.db');

  const baseEnv = {
    PORT: '0',
    DRY_RUN: 'true',
    ALLOW_UNSIGNED_LOCAL_WEBHOOK: 'false',
    BACKEND_API_TOKEN: 'pg-owner-token-123456',
    WHATSAPP_VERIFY_TOKEN: 'pg-verify-token',
    META_APP_SECRET: 'pg-meta-secret',
    PAYMENT_WEBHOOK_SECRET: 'pg-pay-secret',
    MERCHANT_UPI_ID: 'sapnaskitchen@upi',
    CHEF_WHATSAPP_NUMBER: '+917490070723',
    BUSINESS_WHATSAPP_NUMBER: '+918866021829',
  };

  // 1. Seed initial data into SQLite
  const sqliteApp = await createAppServer({ ...baseEnv, DB_PATH: sqlitePath });
  await new Promise((r) => sqliteApp.server.listen(0, '127.0.0.1', r));
  const sUrl = `http://127.0.0.1:${sqliteApp.server.address().port}`;
  const authHeaders = { Authorization: `Bearer ${baseEnv.BACKEND_API_TOKEN}`, 'Content-Type': 'application/json' };

  await fetch(`${sUrl}/api/menu`, {
    method: 'POST',
    headers: authHeaders,
    body: JSON.stringify({
      items: [
        { name: 'Chicken Dry', pricePaise: 10000, isVeg: false },
        { name: 'Chicken Tikka', pricePaise: 20000, isVeg: false },
      ],
    }),
  });

  async function postWa(targetUrl, from, id, body) {
    const p = JSON.stringify({
      object: 'whatsapp_business_account',
      entry: [{ changes: [{ value: { contacts: [{ wa_id: from, profile: { name: 'Riya' } }], messages: [{ from, id, timestamp: '1765780000', type: 'text', text: { body } }] } }] }],
    });
    const res = await fetch(`${targetUrl}/webhook/whatsapp`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-hub-signature-256': signMeta(p, baseEnv.META_APP_SECRET) },
      body: p,
    });
    assert.equal(res.status, 200);
    return res.json();
  }

  await postWa(sUrl, '919876543210', 'wamid.pg.1', '1 Chicken Tikka');
  await postWa(sUrl, '919876543210', 'wamid.pg.2', 'Address: Haripura, Maninagar East');
  await postWa(sUrl, '919876543210', 'wamid.pg.3', 'YES');
  await new Promise((r) => sqliteApp.server.close(async () => { await sqliteApp.db.close(); r(); }));

  // 2. Migrate SQLite -> PostgreSQL without losing data
  const mig = await migrateSqliteToPostgres({ dbPath: sqlitePath, databaseUrl: TEST_PG_URL });
  assert.equal(mig.skipped, false);
  assert.equal(mig.counts.menu_items.targetTotal, 2);
  assert.equal(mig.counts.orders.targetTotal, 1);
  assert.equal(mig.counts.messages.targetTotal, 6);

  // 3. Boot backend #1 directly against PostgreSQL
  const pgApp1 = await createAppServer({ ...baseEnv, DATABASE_URL: TEST_PG_URL });
  await new Promise((r) => pgApp1.server.listen(0, '127.0.0.1', r));
  const pUrl1 = `http://127.0.0.1:${pgApp1.server.address().port}`;

  const h1 = await (await fetch(`${pUrl1}/health`)).json();
  assert.equal(h1.databaseEngine, 'postgres');

  let sync1 = await (await fetch(`${pUrl1}/api/sync`, { headers: authHeaders })).json();
  assert.equal(sync1.orders.length, 1);
  const migratedOrder = sync1.orders[0];

  // Chef READY + Verified Payment on PostgreSQL
  await postWa(pUrl1, '917490070723', 'wamid.pg.chef.1', `READY ${migratedOrder.orderNumber}`);
  const payBody = JSON.stringify({ order_number: migratedOrder.orderNumber, transaction_id: 'TX_PG_200', amount_paise: 20000, status: 'CAPTURED' });
  const payRes = await fetch(`${pUrl1}/webhook/payment`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'x-payment-signature': signPayment(payBody, baseEnv.PAYMENT_WEBHOOK_SECRET) },
    body: payBody,
  });
  assert.equal(payRes.status, 200);

  // Create a 2nd order on PostgreSQL to prove migrated serial sequences increment cleanly
  await postWa(pUrl1, '919900112233', 'wamid.pg.o2.1', '1 Chicken Dry');
  await postWa(pUrl1, '919900112233', 'wamid.pg.o2.2', 'Address: Satellite, Ahmedabad');
  await postWa(pUrl1, '919900112233', 'wamid.pg.o2.3', 'YES');

  // Simulate Cloud Run container scale-to-zero / restart!
  await new Promise((r) => pgApp1.server.close(async () => { await pgApp1.db.close(); r(); }));

  // 4. Boot fresh container #2 against PostgreSQL -> verify full persistence
  const pgApp2 = await createAppServer({ ...baseEnv, DATABASE_URL: TEST_PG_URL });
  await new Promise((r) => pgApp2.server.listen(0, '127.0.0.1', r));
  const pUrl2 = `http://127.0.0.1:${pgApp2.server.address().port}`;

  const sync2 = await (await fetch(`${pUrl2}/api/sync`, { headers: authHeaders })).json();
  assert.equal(sync2.orders.length, 2);
  assert.equal(sync2.dashboard.verifiedTurnoverTodayPaise, 20000);
  assert.equal(sync2.dashboard.paidOrdersCount, 1);
  assert.equal(sync2.dashboard.unpaidOrdersCount, 1);

  const exportRes = await (await fetch(`${pUrl2}/api/backup/export`, { headers: authHeaders })).json();
  assert.equal(exportRes.engine, 'postgres');
  assert.equal(exportRes.tables.orders.length, 2);

  await new Promise((r) => pgApp2.server.close(async () => { await pgApp2.db.close(); r(); }));
  fs.rmSync(tmpDir, { recursive: true, force: true });
});
