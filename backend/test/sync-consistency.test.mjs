import test from 'node:test';
import assert from 'node:assert/strict';
import os from 'node:os';
import path from 'node:path';
import fs from 'node:fs';
import { createAppServer } from '../src/server.mjs';

test('2-way sync consistency: Menu, Expenses, Customers, Orders, and Financial totals match between App and Admin', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-sync-'));
  const dbPath = path.join(tmpDir, 'sync.sqlite');
  const { server, db } = await createAppServer({
    PORT: '0',
    DATABASE_URL: '',
    DB_PATH: dbPath,
    BACKEND_API_TOKEN: 'sync-test-token',
    DRY_RUN: 'true',
  });

  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const addr = server.address();
  const baseUrl = `http://127.0.0.1:${addr.port}`;
  const auth = { 'Content-Type': 'application/json', Authorization: 'Bearer sync-test-token' };

  try {
    const t0 = Date.now();

    // 1. Simulate Android App syncing local Menu, Customers, Orders, and Expenses UP to backend
    const appSyncRes = await fetch(`${baseUrl}/api/business/sync`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({
        menu: [
          { name: 'Chicken Curry 500gm', category: 'Chicken', unit: '500 gm', pricePaise: 42000, costPaise: 22000, isAvailable: true, updatedAt: t0 },
          { name: 'Mutton Curry 500gm', category: 'Mutton', unit: '500 gm', pricePaise: 84000, costPaise: 48000, isAvailable: true, updatedAt: t0 },
        ],
        customers: [
          { name: 'Parth', phone: '+919876543210', area: 'Maninagar', address: 'Block A', notes: '', createdAt: t0, updatedAt: t0 },
        ],
        orders: [
          {
            orderNumber: 'SK-261228-101',
            customerName: 'Parth',
            customerPhone: '+919876543210',
            area: 'Maninagar',
            deliveryAddress: 'Block A',
            subtotalPaise: 84000,
            discountPaise: 0,
            deliveryFeePaise: 0,
            totalPaise: 84000,
            paidAmountPaise: 84000,
            paymentStatus: 'PAID_VERIFIED',
            paymentMethod: 'UPI',
            status: 'PREPARING',
            orderAt: t0,
            requestedDeliveryAt: t0 + 3 * 86400_000,
            reminderMinutesBefore: 180,
            createdAt: t0,
            updatedAt: t0,
            items: [{ name: 'Chicken Curry 500gm', unit: '500 gm', quantity: 2, unitPricePaise: 42000 }],
          },
        ],
        expenses: [
          { amountPaise: 150000, spentAt: t0, category: 'RAW_CHICKEN', description: 'Chicken 5kg', paymentMethod: 'CASH', createdAt: t0, updatedAt: t0 },
          { amountPaise: 45000, spentAt: t0 + 1, category: 'BAG', description: 'Carry Bags', paymentMethod: 'UPI', createdAt: t0, updatedAt: t0 },
          { amountPaise: 60000, spentAt: t0 + 2, category: 'PLASTIC_CONTAINER', description: '500ml Boxes', paymentMethod: 'CASH', createdAt: t0, updatedAt: t0 },
          { amountPaise: 30000, spentAt: t0 + 3, category: 'PETROL', description: 'Delivery Petrol', paymentMethod: 'UPI', createdAt: t0, updatedAt: t0 },
          { amountPaise: 25000, spentAt: t0 + 4, category: 'MATERIAL', description: 'Kitchen Material', paymentMethod: 'CASH', createdAt: t0, updatedAt: t0 },
        ],
      }),
    });
    assert.equal(appSyncRes.status, 200);

    // 2. Verify Admin snapshot matches App data 1:1
    const snap1 = await fetch(`${baseUrl}/api/business/snapshot`, { headers: auth }).then((r) => r.json());
    assert.equal(snap1.menu.length, 2);
    assert.equal(snap1.customers.length, 1);
    assert.equal(snap1.orders.length, 1);
    assert.equal(snap1.orders[0].status, 'PREPARING');
    assert.equal(snap1.orders[0].reminderMinutesBefore, 180);
    assert.equal(snap1.expenses.length, 5);

    // 3. Admin adds a new Menu item, updates Order status to DELIVERED, and adds Mutton + Material expenses
    const adminMenuRes = await fetch(`${baseUrl}/api/menu`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ name: 'Chicken Dry 500gm', category: 'Chicken', unit: '500 gm', pricePaise: 45000, costPaise: 24000, isAvailable: true }),
    });
    assert.equal(adminMenuRes.status, 201);

    const adminOrderEditRes = await fetch(`${baseUrl}/api/business/orders`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({
        id: snap1.orders[0].id,
        customerName: 'Parth',
        customerPhone: '+919876543210',
        items: [{ name: 'Chicken Curry 500gm', unit: '500 gm', quantity: 2, unitPricePaise: 42000 }],
        status: 'DELIVERED',
        paidAmountPaise: 84000,
        paymentStatus: 'PAID_VERIFIED',
      }),
    });
    assert.equal(adminOrderEditRes.status, 200);

    const adminExpRes = await fetch(`${baseUrl}/api/business/expenses`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ description: 'Mutton 2kg', category: 'Mutton', amountPaise: 160000, spentAt: t0 + 5, paymentMethod: 'CASH' }),
    });
    assert.equal(adminExpRes.status, 201);

    // 4. App re-syncs with Admin changes (and sends its older order timestamp, which must NOT overwrite newer Admin DELIVERED status)
    const appResync = await fetch(`${baseUrl}/api/business/sync`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({
        menu: [{ name: 'Chicken Curry 500gm', category: 'Chicken', unit: '500 gm', pricePaise: 42000, isAvailable: true, updatedAt: t0 }],
        orders: [{ orderNumber: 'SK-261228-101', customerName: 'Parth', customerPhone: '+919876543210', status: 'PREPARING', updatedAt: t0 }],
        expenses: [{ amountPaise: 150000, spentAt: t0, category: 'RAW_CHICKEN', description: 'Chicken 5kg', updatedAt: t0 }],
      }),
    }).then((r) => r.json());

    assert.equal(appResync.menu.length, 3, 'App should see all 3 menu items without duplicates');
    assert.equal(appResync.orders.length, 1, 'App should not duplicate SK-261228-101');
    assert.equal(appResync.orders[0].status, 'DELIVERED', 'Newer Admin DELIVERED status must be preserved');
    assert.equal(appResync.expenses.length, 6, 'App should see all 6 expenses without duplicates');

    const totalRev = appResync.orders.filter((o) => o.status === 'DELIVERED').reduce((s, o) => s + o.totalPaise, 0);
    const totalExp = appResync.expenses.reduce((s, e) => s + e.amountPaise, 0);
    assert.equal(totalRev, 84000);
    assert.equal(totalExp, 470000);

    // 5. Quick 1-click order status update & Delete Sync tombstone check
    const patchRes = await fetch(`${baseUrl}/api/business/orders/${snap1.orders[0].id}/status`, {
      method: 'PATCH',
      headers: auth,
      body: JSON.stringify({ status: 'READY' }),
    });
    assert.equal(patchRes.status, 200);

    const delOrderRes = await fetch(`${baseUrl}/api/business/orders/${snap1.orders[0].id}`, { method: 'DELETE', headers: auth });
    assert.equal(delOrderRes.status, 200);

    const afterDelSync = await fetch(`${baseUrl}/api/business/sync`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({
        orders: [{ orderNumber: 'SK-261228-101', customerName: 'Parth', customerPhone: '+919876543210', status: 'PREPARING', updatedAt: t0 }],
      }),
    }).then((r) => r.json());
    assert.equal(afterDelSync.orders.length, 0, 'Deleted order must not be resurrected by older phone sync');
    assert.ok(afterDelSync.deleted.orders.includes('SK-261228-101'));
  } finally {
    await new Promise((resolve) => server.close(resolve));
    await db.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
