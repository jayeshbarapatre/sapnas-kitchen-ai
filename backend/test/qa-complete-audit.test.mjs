import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { createAppServer } from '../src/server.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const TOKEN = 'qa-audit-secret-token';

async function createIsolatedServer() {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-qa-audit-'));
  const dbPath = path.join(tmpDir, 'qa.db');
  const { server, db } = await createAppServer({
    PORT: '0',
    DB_PATH: dbPath,
    BACKEND_API_TOKEN: TOKEN,
    WHATSAPP_VERIFY_TOKEN: 'verify-qa',
    DRY_RUN: 'true',
    ALLOW_UNSIGNED_LOCAL_WEBHOOK: 'true',
    AUTO_REPLY_ENABLED: 'false',
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  return {
    port: server.address().port,
    close: async () => {
      await new Promise((resolve) => server.close(resolve));
      await db.close?.().catch(() => {});
      fs.rmSync(tmpDir, { recursive: true, force: true });
    },
  };
}

test('COMPLETE QA AUDIT: Security, Admin CRUD, Customer Flow, Sync, Porter Booking & Edge Cases', async () => {
  const srv = await createIsolatedServer();
  const base = `http://127.0.0.1:${srv.port}`;
  const auth = { Authorization: `Bearer ${TOKEN}`, 'Content-Type': 'application/json' };

  try {
    // 1. UI JS Syntax & Public Pages
    for (const file of ['admin.html', 'customer-menu.html']) {
      const html = fs.readFileSync(path.join(__dirname, '..', 'src', file), 'utf8');
      const m = html.match(/<script>([\s\S]*?)<\/script>/);
      assert.ok(m, `${file} has <script>`);
      new vm.Script(m[1]);
    }

    const t0 = Date.now();
    const menuHtmlRes = await fetch(`${base}/menu`);
    assert.equal(menuHtmlRes.status, 200);
    const menuHtml = await menuHtmlRes.text();
    assert.ok(menuHtml.includes('maxlength="10"'), 'Customer menu enforces 10-digit phone');
    assert.ok(menuHtml.includes('@sapna_s_kitchen_ahmedabad'), 'Customer menu shows Instagram handle');
    assert.ok(Date.now() - t0 < 1000, 'Customer menu loads fast');

    // 2. Security & Auth Audit
    for (const endpoint of ['/api/business/snapshot', '/api/menu', '/api/business/orders', '/api/business/expenses']) {
      const unauth = await fetch(`${base}${endpoint}`);
      assert.equal(unauth.status, 401, `${endpoint} blocks unauthenticated access`);
      const badTok = await fetch(`${base}${endpoint}`, { headers: { Authorization: 'Bearer wrong-token' } });
      assert.equal(badTok.status, 401, `${endpoint} rejects invalid token`);
    }

    const loginBad = await fetch(`${base}/api/admin/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: 'admin', password: 'wrong-password' }),
    });
    assert.equal(loginBad.status, 401, 'Admin login rejects wrong credentials');

    // 3. Menu Management & Availability Sync
    const addDish = await fetch(`${base}/api/menu`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({
        name: 'QA Chicken Tikka',
        category: 'Starters',
        pricePaise: 32000,
        costPaise: 18000,
        unit: '500 gm',
        description: 'Charcoal grilled',
        isAvailable: true,
      }),
    });
    assert.equal(addDish.status, 201);
    const dishId = (await addDish.json()).id;

    // Customer menu must omit costPaise
    const pubMenu1 = await (await fetch(`${base}/api/public/menu`)).json();
    const tikkaPub = pubMenu1.menu.find((m) => m.id === dishId);
    assert.ok(tikkaPub, 'Added dish appears in customer menu');
    assert.equal(tikkaPub.pricePaise, 32000);
    assert.equal(tikkaPub.costPaise, undefined, 'Customer API must never expose costPaise');

    // Update price & verify sync
    await fetch(`${base}/api/menu`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ id: dishId, name: 'QA Chicken Tikka', category: 'Starters', pricePaise: 35000, costPaise: 18000, unit: '500 gm', isAvailable: true }),
    });
    const pubMenu2 = await (await fetch(`${base}/api/public/menu`)).json();
    assert.equal(pubMenu2.menu.find((m) => m.id === dishId).pricePaise, 35000, 'Price update reflects immediately');

    // Edge case: disable dish -> customer cannot order unavailable dish
    await fetch(`${base}/api/menu`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ id: dishId, name: 'QA Chicken Tikka', category: 'Starters', pricePaise: 35000, costPaise: 18000, unit: '500 gm', isAvailable: false }),
    });
    const orderUnavail = await fetch(`${base}/api/public/order`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        customerName: 'QA User',
        customerPhone: '9876543210',
        area: 'Bopal',
        items: [{ menuItemId: dishId, quantity: 1 }],
      }),
    });
    assert.equal(orderUnavail.status, 400, 'Disabled product cannot be ordered');

    // Re-enable dish for order testing
    await fetch(`${base}/api/menu`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ id: dishId, name: 'QA Chicken Tikka', category: 'Starters', pricePaise: 35000, costPaise: 18000, unit: '500 gm', isAvailable: true }),
    });

    // 4. Edge Cases & Input Validation (10-digit phone, SQLi/XSS safety, zero/negative qty)
    for (const badPhone of ['12345', '1234567890123', 'abcdefghij', '']) {
      const r = await fetch(`${base}/api/public/order`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          customerName: 'QA User',
          customerPhone: badPhone,
          area: 'Bopal',
          items: [{ menuItemId: dishId, quantity: 1 }],
        }),
      });
      assert.equal(r.status, 400, `Rejects invalid mobile "${badPhone}"`);
    }

    const zeroQty = await fetch(`${base}/api/public/order`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        customerName: 'QA User',
        customerPhone: '9876543210',
        area: 'Bopal',
        items: [{ menuItemId: dishId, quantity: 0 }],
      }),
    });
    assert.equal(zeroQty.status, 400, 'Rejects zero quantity order');

    // 5. Customer Order -> Admin Notification -> Accept -> Live Status Sync + Porter Booking
    const xssAddr = "Flat 101 <script>alert('xss')</script> ' OR 1=1 --";
    const orderRes = await fetch(`${base}/api/public/order`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        customerName: 'QA Test Customer',
        customerPhone: '9876543210',
        area: 'Maninagar',
        deliveryAddress: xssAddr,
        notes: 'Less spicy',
        items: [{ menuItemId: dishId, quantity: 2 }],
      }),
    });
    assert.equal(orderRes.status, 201);
    const createdOrder = await orderRes.json();
    assert.equal(createdOrder.totalPaise, 70000, 'Backend calculates 2 x 350 = 700');

    // Verify customer status polling (no PII exposed)
    const stPending = await (await fetch(`${base}/api/public/order-status?orderNumber=${createdOrder.orderNumber}`)).json();
    assert.equal(stPending.status, 'PENDING');
    assert.equal(stPending.customerPhone, undefined, 'Status endpoint leaks no PII');

    // Admin snapshot has order + notification
    const snap1 = await (await fetch(`${base}/api/business/snapshot`, { headers: auth })).json();
    const admOrd = snap1.orders.find((o) => o.orderNumber === createdOrder.orderNumber);
    assert.ok(admOrd, 'Customer order synced to Admin');
    assert.equal(admOrd.deliveryAddress, xssAddr, 'SQLi/XSS string stored safely without SQL error');
    assert.ok(snap1.notifications.some((n) => n.orderNumber === createdOrder.orderNumber), 'Owner notification created');

    // Admin Accepts order -> Customer status updates to CONFIRMED
    const accRes = await fetch(`${base}/api/business/orders/${admOrd.id}/status`, {
      method: 'PATCH',
      headers: auth,
      body: JSON.stringify({ status: 'CONFIRMED' }),
    });
    assert.equal(accRes.status, 200);
    const stConf = await (await fetch(`${base}/api/public/order-status?orderNumber=${createdOrder.orderNumber}`)).json();
    assert.equal(stConf.status, 'CONFIRMED');

    // Fast Porter Booking workflow: Pickup config + 7 booking states
    const pCfg = await fetch(`${base}/api/business/porter-config`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ pickupAddress: "Sapna's Kitchen, Maninagar, Ahmedabad" }),
    });
    assert.equal(pCfg.status, 200);

    const pBad = await fetch(`${base}/api/business/orders/${admOrd.id}/porter-status`, {
      method: 'PATCH',
      headers: auth,
      body: JSON.stringify({ porterStatus: 'INVALID_STATE' }),
    });
    assert.equal(pBad.status, 400, 'Rejects invalid Porter status');

    for (const pState of ['BOOKING_STARTED', 'BOOKING_FAILED', 'BOOKING_CONFIRMED', 'DRIVER_ASSIGNED', 'PICKED_UP', 'DELIVERED']) {
      const pUpd = await fetch(`${base}/api/business/orders/${admOrd.id}/porter-status`, {
        method: 'PATCH',
        headers: auth,
        body: JSON.stringify({ porterStatus: pState }),
      });
      assert.equal(pUpd.status, 200);
    }

    const snap2 = await (await fetch(`${base}/api/business/snapshot`, { headers: auth })).json();
    assert.equal(snap2.porterPickupAddress, "Sapna's Kitchen, Maninagar, Ahmedabad");
    assert.equal(snap2.porterStatusMap[createdOrder.orderNumber], 'DELIVERED');

    // 6. Expense with exact current timestamp + Concurrency test
    const nowTs = Date.now();
    const expRes = await fetch(`${base}/api/business/expenses`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ description: 'QA Chicken', category: 'Chicken', amountPaise: 25000, spentAt: nowTs, paymentMethod: 'CASH' }),
    });
    assert.equal(expRes.status, 201);

    // Concurrent order requests
    const parallel = await Promise.all(
      [1, 2, 3].map((i) =>
        fetch(`${base}/api/public/order`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            customerName: `Concurrent ${i}`,
            customerPhone: `987654321${i}`,
            area: 'Bopal',
            items: [{ menuItemId: dishId, quantity: 1 }],
          }),
        }),
      ),
    );
    parallel.forEach((r) => assert.equal(r.status, 201));
  } finally {
    await srv.close();
  }
});
