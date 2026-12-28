import test from 'node:test';
import assert from 'node:assert/strict';
import os from 'node:os';
import path from 'node:path';
import fs from 'node:fs';
import { createAppServer } from '../src/server.mjs';

test('Admin Web Dashboard & full CRUD APIs (menu, customers, advance orders, expenses, snapshot)', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-admin-test-'));
  const dbPath = path.join(tmpDir, 'test.db');
  const token = 'test-admin-token-123456';
  const { server, db } = await createAppServer({
    PORT: '0',
    DB_PATH: dbPath,
    BACKEND_API_TOKEN: token,
    WHATSAPP_VERIFY_TOKEN: 'verify-123',
    DRY_RUN: 'true',
    ALLOW_UNSIGNED_LOCAL_WEBHOOK: 'true',
    AUTO_REPLY_ENABLED: 'false',
  });

  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const addr = server.address();
  const base = `http://127.0.0.1:${addr.port}`;
  const auth = { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' };

  try {
    // 1. Admin HTML served on /admin
    const htmlRes = await fetch(`${base}/admin`);
    assert.equal(htmlRes.status, 200);
    const html = await htmlRes.text();
    assert.ok(html.includes("Sapna's Kitchen Admin"));

    // 2. Menu item create with unit & costPaise
    const menuRes = await fetch(`${base}/api/menu`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ name: 'Chicken Masala', category: 'Chicken', unit: '500 gm', pricePaise: 32000, costPaise: 17000 }),
    });
    assert.equal(menuRes.status, 201);

    // 3. Customer create
    const custRes = await fetch(`${base}/api/business/customers`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ name: 'Ravi', phone: '9876543210', area: 'Maninagar', address: '12 MG Road' }),
    });
    assert.equal(custRes.status, 201);

    // 4. Advance order create
    const deliveryAt = Date.now() + 3 * 86_400_000;
    const ordRes = await fetch(`${base}/api/business/orders`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({
        customerName: 'Ravi',
        customerPhone: '9876543210',
        items: [{ name: 'Chicken Masala', unit: '500 gm', quantity: 1, unitPricePaise: 32000 }],
        requestedDeliveryAt: deliveryAt,
        reminderMinutesBefore: 180,
        status: 'CONFIRMED',
      }),
    });
    assert.equal(ordRes.status, 201);

    // 5. Expense create
    const expRes = await fetch(`${base}/api/business/expenses`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ description: 'Chicken 10kg', category: 'Chicken Purchase', amountPaise: 220000, paymentMethod: 'CASH' }),
    });
    assert.equal(expRes.status, 201);

    // 6. Snapshot returns everything cleanly
    const snapRes = await fetch(`${base}/api/business/snapshot`, { headers: auth });
    assert.equal(snapRes.status, 200);
    const snap = await snapRes.json();
    assert.equal(snap.menu.length, 1);
    assert.equal(snap.menu[0].unit, '500 gm');
    assert.equal(snap.menu[0].costPaise, 17000);
    assert.equal(snap.customers.length, 1);
    assert.equal(snap.orders.length, 1);
    assert.equal(snap.orders[0].requestedDeliveryAt, deliveryAt);
    assert.equal(snap.expenses.length, 1);
  } finally {
    await new Promise((resolve) => server.close(resolve));
    await db.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
