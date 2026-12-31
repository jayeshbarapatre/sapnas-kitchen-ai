import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import pg from 'pg';

const { Pool, types } = pg;

// Parse PostgreSQL INT8 / BIGINT (OID 20) as JS Number so epoch ms timestamps, paise, and COUNT(*) behave identically to SQLite
types.setTypeParser(20, (val) => (val === null ? null : Number(val)));

function toPgPlaceholders(sql) {
  let idx = 0;
  return sql.replace(/\?/g, () => `$${++idx}`);
}

const PG_SCHEMA_SQL = `
  CREATE TABLE IF NOT EXISTS schema_migrations (
    id TEXT PRIMARY KEY,
    "appliedAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS kv_settings (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS menu_items (
    id BIGSERIAL PRIMARY KEY,
    name TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    category TEXT NOT NULL DEFAULT 'Main',
    "pricePaise" BIGINT NOT NULL,
    "isVeg" INTEGER NOT NULL DEFAULT 0,
    "isAvailable" INTEGER NOT NULL DEFAULT 1,
    "prepTimeMinutes" INTEGER NOT NULL DEFAULT 25,
    "photoUrl" TEXT NOT NULL DEFAULT '',
    "variantsJson" TEXT NOT NULL DEFAULT '[]',
    "addonsJson" TEXT NOT NULL DEFAULT '[]',
    "availableUntil" BIGINT,
    "isArchived" INTEGER NOT NULL DEFAULT 0,
    "updatedAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS menu_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    "menuItemId" BIGINT,
    "itemName" TEXT NOT NULL,
    action TEXT NOT NULL,
    "summary" TEXT NOT NULL,
    "oldPricePaise" BIGINT,
    "newPricePaise" BIGINT,
    "actor" TEXT NOT NULL DEFAULT 'OWNER',
    "createdAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS conversations (
    id BIGSERIAL PRIMARY KEY,
    "customerPhone" TEXT NOT NULL UNIQUE,
    "customerName" TEXT NOT NULL DEFAULT '',
    "workflowState" TEXT NOT NULL DEFAULT 'AI_ACTIVE',
    "manualTakeover" INTEGER NOT NULL DEFAULT 0,
    "failedUnderstandCount" INTEGER NOT NULL DEFAULT 0,
    "takeoverReason" TEXT NOT NULL DEFAULT '',
    "assignedAgentName" TEXT,
    "takeoverBy" TEXT,
    "lastCompletedStep" TEXT NOT NULL DEFAULT '',
    "activeIncidentKey" TEXT,
    "linkedOrderId" BIGINT,
    "agentSessionJson" TEXT NOT NULL DEFAULT '',
    "lastMessagePreview" TEXT NOT NULL DEFAULT '',
    "lastMessageAt" BIGINT NOT NULL,
    "createdAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS messages (
    id BIGSERIAL PRIMARY KEY,
    "conversationId" BIGINT NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    direction TEXT NOT NULL,
    author TEXT NOT NULL,
    body TEXT NOT NULL,
    "externalKey" TEXT UNIQUE,
    "deliveryStatus" TEXT NOT NULL DEFAULT 'STORED',
    "createdAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS orders (
    id BIGSERIAL PRIMARY KEY,
    "orderNumber" TEXT NOT NULL UNIQUE,
    "conversationId" BIGINT REFERENCES conversations(id),
    "customerPhone" TEXT NOT NULL,
    "customerName" TEXT NOT NULL,
    "deliveryAddress" TEXT NOT NULL,
    "itemsJson" TEXT NOT NULL,
    "subtotalPaise" BIGINT NOT NULL,
    "deliveryFeePaise" BIGINT NOT NULL DEFAULT 0,
    "totalPaise" BIGINT NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL,
    "paymentStatus" TEXT NOT NULL DEFAULT 'UNPAID',
    "paidAmountPaise" BIGINT NOT NULL DEFAULT 0,
    "paymentReference" TEXT,
    "paymentVerifiedAt" BIGINT,
    "porterReference" TEXT,
    "porterTrackingUrl" TEXT,
    "deliveryStatus" TEXT NOT NULL DEFAULT 'NOT_BOOKED',
    "requestKey" TEXT UNIQUE,
    "customerConfirmedAt" BIGINT,
    "confirmedAt" BIGINT,
    "readyAt" BIGINT,
    "deliveredAt" BIGINT,
    "createdAt" BIGINT NOT NULL,
    "updatedAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS payment_records (
    id BIGSERIAL PRIMARY KEY,
    "orderId" BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    "orderNumber" TEXT NOT NULL,
    "customerPhone" TEXT NOT NULL,
    "amountPaise" BIGINT NOT NULL,
    method TEXT NOT NULL,
    status TEXT NOT NULL,
    "gatewayTransactionId" TEXT UNIQUE,
    "qrPayload" TEXT,
    "screenshotNote" TEXT,
    "dedupeKey" TEXT NOT NULL UNIQUE,
    "failureReason" TEXT,
    "verifiedAt" BIGINT,
    "verifiedBy" TEXT,
    "createdAt" BIGINT NOT NULL,
    "updatedAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS takeover_incidents (
    id BIGSERIAL PRIMARY KEY,
    "incidentKey" TEXT NOT NULL UNIQUE,
    "conversationId" BIGINT NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    "customerPhone" TEXT NOT NULL,
    "customerName" TEXT NOT NULL,
    "orderId" BIGINT,
    "orderNumber" TEXT,
    state TEXT NOT NULL,
    reason TEXT NOT NULL,
    "reasonDetail" TEXT NOT NULL DEFAULT '',
    "lastCustomerMessage" TEXT NOT NULL DEFAULT '',
    "lastCompletedStep" TEXT NOT NULL DEFAULT '',
    "requiredAction" TEXT NOT NULL DEFAULT '',
    "assignedAgent" TEXT,
    "takenOverBy" TEXT,
    "takenOverAt" BIGINT,
    "resolvedBy" TEXT,
    "resolvedAt" BIGINT,
    "escalatedCount" INTEGER NOT NULL DEFAULT 1,
    "createdAt" BIGINT NOT NULL,
    "updatedAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS owner_notifications (
    id BIGSERIAL PRIMARY KEY,
    "eventKey" TEXT NOT NULL UNIQUE,
    category TEXT NOT NULL,
    "eventType" TEXT NOT NULL,
    priority TEXT NOT NULL,
    title TEXT NOT NULL,
    body TEXT NOT NULL,
    "orderId" BIGINT,
    "orderNumber" TEXT,
    "conversationId" BIGINT,
    "customerPhone" TEXT,
    "statusLabel" TEXT,
    "amountPaise" BIGINT,
    "takeoverReason" TEXT,
    "lastCustomerMessage" TEXT,
    "lastCompletedStep" TEXT,
    "requiredAction" TEXT,
    "isRead" INTEGER NOT NULL DEFAULT 0,
    "deliveryStatus" TEXT NOT NULL DEFAULT 'BACKEND_STORED',
    "deliveryError" TEXT,
    "createdAt" BIGINT NOT NULL,
    "updatedAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS webhook_dedupe (
    "dedupeKey" TEXT PRIMARY KEY,
    source TEXT NOT NULL,
    summary TEXT NOT NULL DEFAULT '',
    "createdAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS sync_deletes (
    "entityType" TEXT NOT NULL,
    "entityKey" TEXT NOT NULL,
    "deletedAt" BIGINT NOT NULL,
    PRIMARY KEY ("entityType", "entityKey")
  );

  CREATE TABLE IF NOT EXISTS customers (
    id BIGSERIAL PRIMARY KEY,
    name TEXT NOT NULL,
    phone TEXT NOT NULL UNIQUE,
    area TEXT NOT NULL DEFAULT '',
    address TEXT NOT NULL DEFAULT '',
    notes TEXT NOT NULL DEFAULT '',
    "createdAt" BIGINT NOT NULL,
    "updatedAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS expenses (
    id BIGSERIAL PRIMARY KEY,
    "amountPaise" BIGINT NOT NULL,
    "spentAt" BIGINT NOT NULL,
    category TEXT NOT NULL,
    description TEXT NOT NULL,
    "paymentMethod" TEXT NOT NULL DEFAULT 'CASH',
    "orderId" BIGINT,
    notes TEXT NOT NULL DEFAULT '',
    "createdAt" BIGINT NOT NULL,
    "updatedAt" BIGINT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS device_tokens (
    token TEXT PRIMARY KEY,
    platform TEXT NOT NULL DEFAULT 'android',
    "updatedAt" BIGINT NOT NULL
  );
`;

const SQLITE_SCHEMA_SQL = `
  CREATE TABLE IF NOT EXISTS schema_migrations (
    id TEXT PRIMARY KEY,
    "appliedAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS kv_settings (
    key TEXT PRIMARY KEY,
    value TEXT NOT NULL
  );

  CREATE TABLE IF NOT EXISTS menu_items (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    description TEXT NOT NULL DEFAULT '',
    category TEXT NOT NULL DEFAULT 'Main',
    "pricePaise" INTEGER NOT NULL,
    "isVeg" INTEGER NOT NULL DEFAULT 0,
    "isAvailable" INTEGER NOT NULL DEFAULT 1,
    "prepTimeMinutes" INTEGER NOT NULL DEFAULT 25,
    "photoUrl" TEXT NOT NULL DEFAULT '',
    "variantsJson" TEXT NOT NULL DEFAULT '[]',
    "addonsJson" TEXT NOT NULL DEFAULT '[]',
    "availableUntil" INTEGER,
    "isArchived" INTEGER NOT NULL DEFAULT 0,
    "updatedAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS menu_audit_logs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    "menuItemId" INTEGER,
    "itemName" TEXT NOT NULL,
    action TEXT NOT NULL,
    "summary" TEXT NOT NULL,
    "oldPricePaise" INTEGER,
    "newPricePaise" INTEGER,
    "actor" TEXT NOT NULL DEFAULT 'OWNER',
    "createdAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS conversations (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    "customerPhone" TEXT NOT NULL UNIQUE,
    "customerName" TEXT NOT NULL DEFAULT '',
    "workflowState" TEXT NOT NULL DEFAULT 'AI_ACTIVE',
    "manualTakeover" INTEGER NOT NULL DEFAULT 0,
    "failedUnderstandCount" INTEGER NOT NULL DEFAULT 0,
    "takeoverReason" TEXT NOT NULL DEFAULT '',
    "assignedAgentName" TEXT,
    "takeoverBy" TEXT,
    "lastCompletedStep" TEXT NOT NULL DEFAULT '',
    "activeIncidentKey" TEXT,
    "linkedOrderId" INTEGER,
    "agentSessionJson" TEXT NOT NULL DEFAULT '',
    "lastMessagePreview" TEXT NOT NULL DEFAULT '',
    "lastMessageAt" INTEGER NOT NULL,
    "createdAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS messages (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    "conversationId" INTEGER NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    direction TEXT NOT NULL,
    author TEXT NOT NULL,
    body TEXT NOT NULL,
    "externalKey" TEXT UNIQUE,
    "deliveryStatus" TEXT NOT NULL DEFAULT 'STORED',
    "createdAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS orders (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    "orderNumber" TEXT NOT NULL UNIQUE,
    "conversationId" INTEGER REFERENCES conversations(id),
    "customerPhone" TEXT NOT NULL,
    "customerName" TEXT NOT NULL,
    "deliveryAddress" TEXT NOT NULL,
    "itemsJson" TEXT NOT NULL,
    "subtotalPaise" INTEGER NOT NULL,
    "deliveryFeePaise" INTEGER NOT NULL DEFAULT 0,
    "totalPaise" INTEGER NOT NULL,
    notes TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL,
    "paymentStatus" TEXT NOT NULL DEFAULT 'UNPAID',
    "paidAmountPaise" INTEGER NOT NULL DEFAULT 0,
    "paymentReference" TEXT,
    "paymentVerifiedAt" INTEGER,
    "porterReference" TEXT,
    "porterTrackingUrl" TEXT,
    "deliveryStatus" TEXT NOT NULL DEFAULT 'NOT_BOOKED',
    "requestKey" TEXT UNIQUE,
    "customerConfirmedAt" INTEGER,
    "confirmedAt" INTEGER,
    "readyAt" INTEGER,
    "deliveredAt" INTEGER,
    "createdAt" INTEGER NOT NULL,
    "updatedAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS payment_records (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    "orderId" INTEGER NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    "orderNumber" TEXT NOT NULL,
    "customerPhone" TEXT NOT NULL,
    "amountPaise" INTEGER NOT NULL,
    method TEXT NOT NULL,
    status TEXT NOT NULL,
    "gatewayTransactionId" TEXT UNIQUE,
    "qrPayload" TEXT,
    "screenshotNote" TEXT,
    "dedupeKey" TEXT NOT NULL UNIQUE,
    "failureReason" TEXT,
    "verifiedAt" INTEGER,
    "verifiedBy" TEXT,
    "createdAt" INTEGER NOT NULL,
    "updatedAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS takeover_incidents (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    "incidentKey" TEXT NOT NULL UNIQUE,
    "conversationId" INTEGER NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    "customerPhone" TEXT NOT NULL,
    "customerName" TEXT NOT NULL,
    "orderId" INTEGER,
    "orderNumber" TEXT,
    state TEXT NOT NULL,
    reason TEXT NOT NULL,
    "reasonDetail" TEXT NOT NULL DEFAULT '',
    "lastCustomerMessage" TEXT NOT NULL DEFAULT '',
    "lastCompletedStep" TEXT NOT NULL DEFAULT '',
    "requiredAction" TEXT NOT NULL DEFAULT '',
    "assignedAgent" TEXT,
    "takenOverBy" TEXT,
    "takenOverAt" INTEGER,
    "resolvedBy" TEXT,
    "resolvedAt" INTEGER,
    "escalatedCount" INTEGER NOT NULL DEFAULT 1,
    "createdAt" INTEGER NOT NULL,
    "updatedAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS owner_notifications (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    "eventKey" TEXT NOT NULL UNIQUE,
    category TEXT NOT NULL,
    "eventType" TEXT NOT NULL,
    priority TEXT NOT NULL,
    title TEXT NOT NULL,
    body TEXT NOT NULL,
    "orderId" INTEGER,
    "orderNumber" TEXT,
    "conversationId" INTEGER,
    "customerPhone" TEXT,
    "statusLabel" TEXT,
    "amountPaise" INTEGER,
    "takeoverReason" TEXT,
    "lastCustomerMessage" TEXT,
    "lastCompletedStep" TEXT,
    "requiredAction" TEXT,
    "isRead" INTEGER NOT NULL DEFAULT 0,
    "deliveryStatus" TEXT NOT NULL DEFAULT 'BACKEND_STORED',
    "deliveryError" TEXT,
    "createdAt" INTEGER NOT NULL,
    "updatedAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS webhook_dedupe (
    "dedupeKey" TEXT PRIMARY KEY,
    source TEXT NOT NULL,
    summary TEXT NOT NULL DEFAULT '',
    "createdAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS device_tokens (
    token TEXT PRIMARY KEY,
    platform TEXT NOT NULL DEFAULT 'android',
    "updatedAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS sync_deletes (
    "entityType" TEXT NOT NULL,
    "entityKey" TEXT NOT NULL,
    "deletedAt" INTEGER NOT NULL,
    PRIMARY KEY ("entityType", "entityKey")
  );

  CREATE TABLE IF NOT EXISTS customers (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    phone TEXT NOT NULL UNIQUE,
    area TEXT NOT NULL DEFAULT '',
    address TEXT NOT NULL DEFAULT '',
    notes TEXT NOT NULL DEFAULT '',
    "createdAt" INTEGER NOT NULL,
    "updatedAt" INTEGER NOT NULL
  );

  CREATE TABLE IF NOT EXISTS expenses (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    "amountPaise" INTEGER NOT NULL,
    "spentAt" INTEGER NOT NULL,
    category TEXT NOT NULL,
    description TEXT NOT NULL,
    "paymentMethod" TEXT NOT NULL DEFAULT 'CASH',
    "orderId" INTEGER,
    notes TEXT NOT NULL DEFAULT '',
    "createdAt" INTEGER NOT NULL,
    "updatedAt" INTEGER NOT NULL
  );
`;

const ALL_TABLES = [
  'kv_settings',
  'menu_items',
  'menu_audit_logs',
  'customers',
  'expenses',
  'conversations',
  'messages',
  'orders',
  'payment_records',
  'takeover_incidents',
  'owner_notifications',
  'webhook_dedupe',
  'device_tokens',
];

function quoteCols(cols) {
  return cols.map((c) => `"${c}"`).join(', ');
}

export async function openDatabase({ databaseUrl = '', dbPath = './data/sapnas_kitchen.db' } = {}) {
  const cleanPgUrl = String(databaseUrl || '').trim();
  if (cleanPgUrl) {
    const isLocal = /@(localhost|127\.0\.0\.1|host\.docker\.internal)[:/]/i.test(cleanPgUrl);
    const sslDisabled = /sslmode=disable/i.test(cleanPgUrl);
    const pool = new Pool({
      connectionString: cleanPgUrl,
      max: Number(process.env.PG_POOL_MAX || 5),
      idleTimeoutMillis: 20_000,
      connectionTimeoutMillis: 10_000,
      keepAlive: true,
      keepAliveInitialDelayMillis: 10_000,
      ssl: !isLocal && !sslDisabled ? { rejectUnauthorized: false } : false,
    });
    // Prevent serverless PostgreSQL (Neon) idle socket resets (ECONNRESET) from crashing Node
    pool.on('error', (err) => {
      console.warn('[pg-pool] idle client error:', err?.code || err?.message || err);
    });

    // Apply idempotent DDL & seed defaults
    await pool.query(PG_SCHEMA_SQL);
    await pool.query(`
      ALTER TABLE menu_items ADD COLUMN IF NOT EXISTS "photoUrl" TEXT NOT NULL DEFAULT '';
      ALTER TABLE menu_items ADD COLUMN IF NOT EXISTS "variantsJson" TEXT NOT NULL DEFAULT '[]';
      ALTER TABLE menu_items ADD COLUMN IF NOT EXISTS "addonsJson" TEXT NOT NULL DEFAULT '[]';
      ALTER TABLE menu_items ADD COLUMN IF NOT EXISTS "availableUntil" BIGINT;
      ALTER TABLE menu_items ADD COLUMN IF NOT EXISTS "isArchived" INTEGER NOT NULL DEFAULT 0;
      ALTER TABLE menu_items ADD COLUMN IF NOT EXISTS "unit" TEXT NOT NULL DEFAULT 'plate';
      ALTER TABLE menu_items ADD COLUMN IF NOT EXISTS "costPaise" BIGINT;
      ALTER TABLE orders ADD COLUMN IF NOT EXISTS "discountPaise" BIGINT NOT NULL DEFAULT 0;
      ALTER TABLE orders ADD COLUMN IF NOT EXISTS "paymentMethod" TEXT NOT NULL DEFAULT 'UPI';
      ALTER TABLE orders ADD COLUMN IF NOT EXISTS "area" TEXT NOT NULL DEFAULT '';
      ALTER TABLE orders ADD COLUMN IF NOT EXISTS "orderAt" BIGINT;
      ALTER TABLE orders ADD COLUMN IF NOT EXISTS "requestedDeliveryAt" BIGINT;
      ALTER TABLE orders ADD COLUMN IF NOT EXISTS "reminderMinutesBefore" INTEGER NOT NULL DEFAULT 180;
    `);
    await pool.query(
      'INSERT INTO schema_migrations (id, "appliedAt") VALUES ($1, $2) ON CONFLICT (id) DO NOTHING',
      ['v2_menu_rich_audit', Date.now()],
    );
    await pool.query(
      `INSERT INTO kv_settings (key, value) VALUES ('kitchenStatus', 'OPEN'), ('aiStatus', 'ACTIVE') ON CONFLICT (key) DO NOTHING`,
    );

    const db = {
      engine: 'postgres',
      async get(sql, params = []) {
        const res = await pool.query(toPgPlaceholders(sql), params);
        return res.rows[0] ?? null;
      },
      async all(sql, params = []) {
        const res = await pool.query(toPgPlaceholders(sql), params);
        return res.rows;
      },
      async run(sql, params = []) {
        const res = await pool.query(toPgPlaceholders(sql), params);
        return { changes: res.rowCount ?? 0, lastInsertRowid: res.rows?.[0]?.id ?? null };
      },
      async insert(table, data, { ignoreConflict = false, hasId = true } = {}) {
        const cols = Object.keys(data);
        const vals = cols.map((c) => data[c]);
        const placeholders = cols.map((_, i) => `$${i + 1}`).join(', ');
        const conflict = ignoreConflict ? ' ON CONFLICT DO NOTHING' : '';
        const returning = hasId ? ' RETURNING id' : '';
        const sql = `INSERT INTO ${table} (${quoteCols(cols)}) VALUES (${placeholders})${conflict}${returning}`;
        const res = await pool.query(sql, vals);
        const inserted = (res.rowCount ?? 0) > 0;
        return { inserted, id: inserted && hasId ? Number(res.rows[0].id) : null };
      },
      async upsert(table, data, conflictCol) {
        const cols = Object.keys(data);
        const vals = cols.map((c) => data[c]);
        const placeholders = cols.map((_, i) => `$${i + 1}`).join(', ');
        const updates = cols
          .filter((c) => c !== conflictCol)
          .map((c) => `"${c}" = EXCLUDED."${c}"`)
          .join(', ');
        const sql = `INSERT INTO ${table} (${quoteCols(cols)}) VALUES (${placeholders}) ON CONFLICT ("${conflictCol}") DO UPDATE SET ${updates}`;
        await pool.query(sql, vals);
      },
      async healthCheck() {
        await pool.query('SELECT 1');
        return true;
      },
      async exportAll() {
        const dump = { exportedAt: new Date().toISOString(), engine: 'postgres', tables: {} };
        for (const t of ALL_TABLES) {
          dump.tables[t] = await db.all(`SELECT * FROM ${t}`);
        }
        return dump;
      },
      async close() {
        await pool.end();
      },
      pool,
    };
    return db;
  }

  // Fallback / local dev & unit tests: node:sqlite
  fs.mkdirSync(path.dirname(dbPath), { recursive: true });
  const raw = new DatabaseSync(dbPath);
  raw.exec('PRAGMA journal_mode = WAL;');
  raw.exec('PRAGMA foreign_keys = ON;');
  raw.exec(SQLITE_SCHEMA_SQL);
  const cols = new Set(raw.prepare('PRAGMA table_info(menu_items)').all().map((c) => c.name));
  if (!cols.has('photoUrl')) raw.exec(`ALTER TABLE menu_items ADD COLUMN "photoUrl" TEXT NOT NULL DEFAULT ''`);
  if (!cols.has('variantsJson')) raw.exec(`ALTER TABLE menu_items ADD COLUMN "variantsJson" TEXT NOT NULL DEFAULT '[]'`);
  if (!cols.has('addonsJson')) raw.exec(`ALTER TABLE menu_items ADD COLUMN "addonsJson" TEXT NOT NULL DEFAULT '[]'`);
  if (!cols.has('availableUntil')) raw.exec(`ALTER TABLE menu_items ADD COLUMN "availableUntil" INTEGER`);
  if (!cols.has('isArchived')) raw.exec(`ALTER TABLE menu_items ADD COLUMN "isArchived" INTEGER NOT NULL DEFAULT 0`);
  if (!cols.has('unit')) raw.exec(`ALTER TABLE menu_items ADD COLUMN "unit" TEXT NOT NULL DEFAULT 'plate'`);
  if (!cols.has('costPaise')) raw.exec(`ALTER TABLE menu_items ADD COLUMN "costPaise" INTEGER`);
  const orderCols = new Set(raw.prepare('PRAGMA table_info(orders)').all().map((c) => c.name));
  if (!orderCols.has('discountPaise')) raw.exec(`ALTER TABLE orders ADD COLUMN "discountPaise" INTEGER NOT NULL DEFAULT 0`);
  if (!orderCols.has('paymentMethod')) raw.exec(`ALTER TABLE orders ADD COLUMN "paymentMethod" TEXT NOT NULL DEFAULT 'UPI'`);
  if (!orderCols.has('area')) raw.exec(`ALTER TABLE orders ADD COLUMN "area" TEXT NOT NULL DEFAULT ''`);
  if (!orderCols.has('orderAt')) raw.exec(`ALTER TABLE orders ADD COLUMN "orderAt" INTEGER`);
  if (!orderCols.has('requestedDeliveryAt')) raw.exec(`ALTER TABLE orders ADD COLUMN "requestedDeliveryAt" INTEGER`);
  if (!orderCols.has('reminderMinutesBefore')) raw.exec(`ALTER TABLE orders ADD COLUMN "reminderMinutesBefore" INTEGER NOT NULL DEFAULT 180`);
  raw.prepare('INSERT OR IGNORE INTO schema_migrations (id, "appliedAt") VALUES (?, ?)').run('v2_menu_rich_audit', Date.now());
  const kvStmt = raw.prepare('INSERT OR IGNORE INTO kv_settings (key, value) VALUES (?, ?)');
  kvStmt.run('kitchenStatus', 'OPEN');
  kvStmt.run('aiStatus', 'ACTIVE');

  const db = {
    engine: 'sqlite',
    async get(sql, params = []) {
      return raw.prepare(sql).get(...params) ?? null;
    },
    async all(sql, params = []) {
      return raw.prepare(sql).all(...params);
    },
    async run(sql, params = []) {
      const r = raw.prepare(sql).run(...params);
      return { changes: Number(r.changes ?? 0), lastInsertRowid: r.lastInsertRowid ? Number(r.lastInsertRowid) : null };
    },
    async insert(table, data, { ignoreConflict = false, hasId = true } = {}) {
      const cols = Object.keys(data);
      const vals = cols.map((c) => data[c]);
      const placeholders = cols.map(() => '?').join(', ');
      const verb = ignoreConflict ? 'INSERT OR IGNORE' : 'INSERT';
      const sql = `${verb} INTO ${table} (${quoteCols(cols)}) VALUES (${placeholders})`;
      const r = raw.prepare(sql).run(...vals);
      const inserted = Number(r.changes ?? 0) > 0;
      return { inserted, id: inserted && hasId ? Number(r.lastInsertRowid) : null };
    },
    async upsert(table, data) {
      const cols = Object.keys(data);
      const vals = cols.map((c) => data[c]);
      const placeholders = cols.map(() => '?').join(', ');
      const sql = `INSERT OR REPLACE INTO ${table} (${quoteCols(cols)}) VALUES (${placeholders})`;
      raw.prepare(sql).run(...vals);
    },
    async healthCheck() {
      raw.prepare('SELECT 1').get();
      return true;
    },
    async exportAll() {
      const dump = { exportedAt: new Date().toISOString(), engine: 'sqlite', tables: {} };
      for (const t of ALL_TABLES) {
        dump.tables[t] = await db.all(`SELECT * FROM ${t}`);
      }
      return dump;
    },
    async close() {
      raw.close();
    },
  };
  return db;
}
