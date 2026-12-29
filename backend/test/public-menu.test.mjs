import test from 'node:test';
import assert from 'node:assert/strict';
import os from 'node:os';
import path from 'node:path';
import fs from 'node:fs';
import { createAppServer } from '../src/server.mjs';

test('Public Menu QR: serves /menu, omits costPaise, generates QR SVG/PNG, and creates PENDING order + owner notification', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-qr-'));
  const dbPath = path.join(tmpDir, 'qr.sqlite');
  const { server, db } = await createAppServer({
    PORT: '0',
    DATABASE_URL: '',
    DB_PATH: dbPath,
    BACKEND_API_TOKEN: 'qr-test-token',
    DRY_RUN: 'true',
  });

  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const addr = server.address();
  const baseUrl = `http://127.0.0.1:${addr.port}`;
  const auth = { 'Content-Type': 'application/json', Authorization: 'Bearer qr-test-token' };

  try {
    // Seed 1 menu item with costPaise (profit info)
    const mRes = await fetch(`${baseUrl}/api/menu`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ name: 'Chicken Curry 500gm', category: 'Chicken', unit: '500 gm', pricePaise: 42000, costPaise: 20000, isAvailable: true }),
    }).then((r) => r.json());

    // 1. Public /menu HTML & /api/public/menu JSON (must NOT expose costPaise)
    const page = await fetch(`${baseUrl}/menu`);
    assert.equal(page.status, 200);
    const pubMenu = await fetch(`${baseUrl}/api/public/menu`).then((r) => r.json());
    assert.equal(pubMenu.menu.length, 1);
    assert.equal(pubMenu.menu[0].pricePaise, 42000);
    assert.equal('costPaise' in pubMenu.menu[0], false, 'costPaise/profit must never be exposed publicly');

    // 2. QR SVG & PNG
    const svgRes = await fetch(`${baseUrl}/api/public/menu-qr.svg?url=${encodeURIComponent(baseUrl + '/menu')}`);
    assert.equal(svgRes.status, 200);
    assert.ok((await svgRes.text()).includes('<svg'));
    const pngRes = await fetch(`${baseUrl}/api/public/menu-qr.png?url=${encodeURIComponent(baseUrl + '/menu')}`);
    assert.equal(pngRes.status, 200);
    assert.equal(pngRes.headers.get('content-type'), 'image/png');

    // 3. Customer submits order via public endpoint
    const ordRes = await fetch(`${baseUrl}/api/public/order`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        customerName: 'Neha Shah',
        customerPhone: '9876543210',
        area: 'Maninagar East',
        deliveryAddress: 'B-12 Parkview',
        gpsLink: 'https://maps.google.com/?q=22.99,72.62',
        notes: 'Medium spicy',
        items: [{ menuItemId: mRes.id, quantity: 2 }],
      }),
    });
    assert.equal(ordRes.status, 201);
    const ordData = await ordRes.json();
    assert.equal(ordData.totalPaise, 84000);

    // 4. Admin snapshot & owner_notifications show the order with name, phone, location
    const snap = await fetch(`${baseUrl}/api/business/snapshot`, { headers: auth }).then((r) => r.json());
    assert.equal(snap.orders.length, 1);
    assert.equal(snap.orders[0].customerName, 'Neha Shah');
    assert.equal(snap.orders[0].customerPhone, '+919876543210');
    assert.equal(snap.orders[0].area, 'Maninagar East');
    assert.equal(snap.orders[0].status, 'PENDING');
    const notifs = await db.all('SELECT * FROM owner_notifications');
    assert.equal(notifs.length, 1);
    assert.ok(notifs[0].body.includes('Neha Shah'));
  } finally {
    await new Promise((resolve) => server.close(resolve));
    await db.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
