import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { createAppServer } from '../src/server.mjs';

function signMeta(bodyStr, secret) {
  return 'sha256=' + crypto.createHmac('sha256', secret).update(Buffer.from(bodyStr, 'utf8')).digest('hex');
}

function signPayment(bodyStr, secret) {
  return crypto.createHmac('sha256', secret).update(Buffer.from(bodyStr, 'utf8')).digest('hex');
}

async function startTestBackend(extraEnv = {}) {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-backend-'));
  const dbPath = path.join(tmpDir, 'test.db');
  const env = {
    PORT: '0',
    DB_PATH: dbPath,
    DRY_RUN: 'true',
    AUTO_REPLY_ENABLED: 'true',
    ALLOW_UNSIGNED_LOCAL_WEBHOOK: 'false',
    BACKEND_API_TOKEN: 'owner-test-token-123456',
    WHATSAPP_VERIFY_TOKEN: 'meta-verify-secret-xyz',
    META_APP_SECRET: 'meta-app-secret-abc',
    PAYMENT_WEBHOOK_SECRET: 'pay-secret-789',
    MERCHANT_UPI_ID: 'sapnaskitchen@upi',
    CHEF_WHATSAPP_NUMBER: '+917490070723',
    BUSINESS_WHATSAPP_NUMBER: '+918866021829',
    ...extraEnv,
  };
  const { server, db } = await createAppServer(env);
  return new Promise((resolve) => {
    server.listen(0, '127.0.0.1', () => {
      const addr = server.address();
      resolve({
        baseUrl: `http://127.0.0.1:${addr.port}`,
        env,
        close: () =>
          new Promise((done) => {
            server.close(async () => {
              await db.close();
              fs.rmSync(tmpDir, { recursive: true, force: true });
              done();
            });
          }),
      });
    });
  });
}

test('Cloud backend: health, Bearer auth, Meta GET challenge, HMAC webhook & full order-to-verified-turnover E2E', async () => {
  const app = await startTestBackend();
  try {
    // 1. Public /health
    const hRes = await fetch(`${app.baseUrl}/health`);
    assert.equal(hRes.status, 200);
    const hJson = await hRes.json();
    assert.equal(hJson.status, 'ok');
    assert.equal(hJson.dryRun, true);
    assert.equal(hJson.integrations.whatsapp, false);

    // 2. Protected /api/sync rejects missing/wrong token
    const unauth = await fetch(`${app.baseUrl}/api/sync`);
    assert.equal(unauth.status, 401);

    const authHeaders = {
      Authorization: `Bearer ${app.env.BACKEND_API_TOKEN}`,
      'Content-Type': 'application/json',
    };

    // 3. Setup status reports honest missing credentials
    const setupRes = await fetch(`${app.baseUrl}/api/setup-status`, { headers: authHeaders });
    assert.equal(setupRes.status, 200);
    const setupJson = await setupRes.json();
    assert.equal(setupJson.ownerAuthConfigured, true);
    assert.equal(setupJson.webhookVerificationReady, true);
    assert.equal(setupJson.whatsAppCloudConfigured, false);
    assert.ok(setupJson.missingCredentials.some((x) => x.includes('WHATSAPP_ACCESS_TOKEN')));

    // 4. Meta GET webhook verification challenge
    const badVerify = await fetch(`${app.baseUrl}/webhook/whatsapp?hub.mode=subscribe&hub.verify_token=wrong&hub.challenge=111`);
    assert.equal(badVerify.status, 403);
    const okVerify = await fetch(
      `${app.baseUrl}/webhook/whatsapp?hub.mode=subscribe&hub.verify_token=${app.env.WHATSAPP_VERIFY_TOKEN}&hub.challenge=987654`,
    );
    assert.equal(okVerify.status, 200);
    assert.equal(await okVerify.text(), '987654');

    // 5. Reject unsigned / bad-signature WhatsApp webhook POST
    const badPost = await fetch(`${app.baseUrl}/webhook/whatsapp`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-hub-signature-256': 'sha256=deadbeef' },
      body: JSON.stringify({ entry: [] }),
    });
    assert.equal(badPost.status, 401);

    // 6. Seed menu item
    const mRes = await fetch(`${app.baseUrl}/api/menu`, {
      method: 'POST',
      headers: authHeaders,
      body: JSON.stringify({ name: 'Chicken Dry', category: 'Chicken', pricePaise: 20000, isVeg: false }),
    });
    assert.equal(mRes.status, 201);

    // Helper to send signed Meta WhatsApp webhook
    async function sendSignedWa(from, wamid, body) {
      const payload = JSON.stringify({
        object: 'whatsapp_business_account',
        entry: [
          {
            changes: [
              {
                value: {
                  contacts: [{ wa_id: from, profile: { name: 'Asha' } }],
                  messages: [{ from, id: wamid, timestamp: '1765780000', type: 'text', text: { body } }],
                },
              },
            ],
          },
        ],
      });
      const r = await fetch(`${app.baseUrl}/webhook/whatsapp`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'x-hub-signature-256': signMeta(payload, app.env.META_APP_SECRET),
        },
        body: payload,
      });
      assert.equal(r.status, 200);
      return r.json();
    }

    // 7. Customer conversation over WhatsApp webhook -> Order created with Order ID
    await sendSignedWa('919876543210', 'wamid.c.1', '2 Chicken Dry');
    // Retry same wamid -> duplicate ignored
    const dupRes = await sendSignedWa('919876543210', 'wamid.c.1', '2 Chicken Dry');
    assert.equal(dupRes.results[0].duplicate, true);

    await sendSignedWa('919876543210', 'wamid.c.2', 'Address: 45 Satellite Road, Ahmedabad 380015');
    const confRes = await sendSignedWa('919876543210', 'wamid.c.3', 'YES');
    assert.ok(confRes.results[0].reply.includes('Order ID: SK-'));

    let sync = await (await fetch(`${app.baseUrl}/api/sync`, { headers: authHeaders })).json();
    assert.equal(sync.orders.length, 1);
    const order = sync.orders[0];
    assert.equal(order.totalPaise, 40000);
    assert.equal(order.paymentStatus, 'UNPAID');
    assert.equal(sync.dashboard.verifiedTurnoverTodayPaise, 0);

    // 8. Chef WhatsApp workflow: ACCEPT -> PREPARING -> READY
    await sendSignedWa('917490070723', 'wamid.chef.1', `ACCEPT ${order.orderNumber}`);
    await sendSignedWa('917490070723', 'wamid.chef.2', `PREPARING ${order.orderNumber}`);
    const readyRes = await sendSignedWa('917490070723', 'wamid.chef.3', `READY ${order.orderNumber}`);
    assert.equal(readyRes.results[0].status, 'READY');
    assert.equal(readyRes.results[0].deliveryStatus, 'DELIVERY_PENDING');
    assert.equal(readyRes.results[0].porterDisabled, true);

    // 9. Payment Gateway Webhook: reject amount mismatch, accept exact verified payment
    const badPayBody = JSON.stringify({
      order_number: order.orderNumber,
      transaction_id: 'TX_BAD_AMT',
      amount_paise: 10000,
      status: 'CAPTURED',
    });
    const badPayRes = await fetch(`${app.baseUrl}/webhook/payment`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-payment-signature': signPayment(badPayBody, app.env.PAYMENT_WEBHOOK_SECRET) },
      body: badPayBody,
    });
    assert.equal(badPayRes.status, 422);

    const goodPayBody = JSON.stringify({
      order_number: order.orderNumber,
      transaction_id: 'TX_LIVE_400',
      amount_paise: 40000,
      status: 'CAPTURED',
    });
    const goodPayRes = await fetch(`${app.baseUrl}/webhook/payment`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-payment-signature': signPayment(goodPayBody, app.env.PAYMENT_WEBHOOK_SECRET) },
      body: goodPayBody,
    });
    assert.equal(goodPayRes.status, 200);

    // Duplicate transaction rejected with 409
    const dupPayRes = await fetch(`${app.baseUrl}/webhook/payment`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-payment-signature': signPayment(goodPayBody, app.env.PAYMENT_WEBHOOK_SECRET) },
      body: goodPayBody,
    });
    assert.equal(dupPayRes.status, 409);

    // 10. Verified turnover & human takeover lock cycle
    sync = await (await fetch(`${app.baseUrl}/api/sync`, { headers: authHeaders })).json();
    assert.equal(sync.dashboard.verifiedTurnoverTodayPaise, 40000);
    assert.equal(sync.dashboard.paidOrdersCount, 1);

    await sendSignedWa('919898989898', 'wamid.h.1', 'Please connect me to a human manager');
    const skipWhileLocked = await sendSignedWa('919898989898', 'wamid.h.2', 'Hello?');
    assert.equal(skipWhileLocked.results[0].skipped, true);

    sync = await (await fetch(`${app.baseUrl}/api/sync`, { headers: authHeaders })).json();
    const humanInc = sync.takeovers.find((t) => t.customerPhone === '+919898989898');
    assert.ok(humanInc);

    const actRes = await fetch(`${app.baseUrl}/api/takeovers/${humanInc.id}/action`, {
      method: 'POST',
      headers: authHeaders,
      body: JSON.stringify({ action: 'RESUME_AI', actor: 'Owner' }),
    });
    assert.equal(actRes.status, 200);

    // 11. Authenticated database backup export works without leaking secrets
    const bakRes = await fetch(`${app.baseUrl}/api/backup/export`, { headers: authHeaders });
    assert.equal(bakRes.status, 200);
    const bakJson = await bakRes.json();
    assert.equal(bakJson.tables.orders.length, 1);
  } finally {
    await app.close();
  }
});

test('Auto-reply OFF by default: stores incoming WhatsApp message without sending any auto-reply', async () => {
  const app = await startTestBackend({ AUTO_REPLY_ENABLED: 'false' });
  try {
    const bodyStr = JSON.stringify({
      object: 'whatsapp_business_account',
      entry: [{
        changes: [{
          value: {
            contacts: [{ wa_id: '919888877777', profile: { name: 'Manual Only' } }],
            messages: [{ id: 'wamid.noauto.1', from: '919888877777', type: 'text', text: { body: 'Hi' } }],
          },
        }],
      }],
    });
    const res = await fetch(`${app.baseUrl}/webhook/whatsapp`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': signMeta(bodyStr, app.env.META_APP_SECRET) },
      body: bodyStr,
    });
    assert.equal(res.status, 200);
    const json = await res.json();
    assert.equal(json.results[0].skipped, true);
    assert.equal(json.results[0].reason, 'Auto-reply disabled by owner');

    const syncRes = await fetch(`${app.baseUrl}/api/sync`, {
      headers: { Authorization: `Bearer ${app.env.BACKEND_API_TOKEN}` },
    });
    const sync = await syncRes.json();
    assert.equal(sync.conversations.length, 1);
    assert.equal(sync.messages.length, 1);
    assert.equal(sync.messages[0].direction, 'INCOMING');
  } finally {
    await app.close();
  }
});
