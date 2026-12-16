import http from 'node:http';
import crypto from 'node:crypto';
import { buildSetupDiagnostics, loadDotEnv, readConfig } from './config.mjs';
import { openDatabase } from './db.mjs';
import { bearerEquals, verifyMetaSignature, verifyPaymentHmac } from './integrations.mjs';
import { createWorkflowEngine } from './workflows.mjs';

function sendJson(res, status, data) {
  const payload = JSON.stringify(data);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(payload);
}

function readRawBody(req, maxBytes = 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(new Error('Payload too large'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

export async function createAppServer(envOverride = null) {
  if (!envOverride) loadDotEnv();
  const cfg = readConfig(envOverride || process.env);
  const db = await openDatabase({ databaseUrl: cfg.databaseUrl, dbPath: cfg.dbPath });
  const engine = createWorkflowEngine(db, cfg);

  const server = http.createServer(async (req, res) => {
    try {
      const url = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
      const pathname = url.pathname;
      const method = (req.method || 'GET').toUpperCase();

      // 1. Public Health Endpoint (exposes zero secrets)
      if (method === 'GET' && (pathname === '/health' || pathname === '/healthz')) {
        await db.healthCheck();
        const diag = buildSetupDiagnostics(cfg);
        return sendJson(res, 200, {
          status: 'ok',
          service: 'sapnas-kitchen-ai-backend',
          businessName: cfg.businessName,
          databaseEngine: db.engine,
          dryRun: cfg.dryRun,
          integrations: {
            whatsapp: diag.whatsAppCloudConfigured,
            webhook: diag.webhookVerificationReady,
            ai: diag.aiConfigured,
            maps: diag.googleMapsConfigured,
            porter: diag.porterConfigured,
            paymentWebhook: diag.paymentWebhookConfigured,
            fcm: diag.fcmConfigured,
          },
        });
      }

      // 1b. Public Privacy Policy page (required by Meta App Review / Publish)
      if (method === 'GET' && (pathname === '/privacy' || pathname === '/privacy-policy')) {
        res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
        res.end(`<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Privacy Policy — ${cfg.businessName}</title>
<style>body{font-family:system-ui,-apple-system,sans-serif;max-width:720px;margin:40px auto;padding:0 20px;line-height:1.6;color:#222}h1{color:#b91c1c}</style>
</head><body>
<h1>Privacy Policy — ${cfg.businessName}</h1>
<p><strong>${cfg.businessName}</strong> operates WhatsApp ordering and delivery coordination for customers in Ahmedabad, Gujarat.</p>
<h2>Information We Collect</h2>
<p>When you message us on WhatsApp, we receive your WhatsApp phone number, profile name, order items, and delivery address solely to confirm, prepare, and deliver your food order.</p>
<h2>How We Use Information</h2>
<p>Your details are used only for order processing, kitchen preparation, Porter rider dispatch, and payment verification. We never sell or share customer data with third-party marketers.</p>
<h2>Data Deletion &amp; Contact</h2>
<p>To request deletion of your order or chat records, contact ${cfg.businessName} at <strong>${cfg.businessWhatsAppNumber}</strong> or visit ${cfg.pickupAddress}.</p>
</body></html>`);
        return;
      }

      // 2. Meta WhatsApp Cloud API Webhook Challenge Verification
      if (method === 'GET' && pathname === '/webhook/whatsapp') {
        const mode = url.searchParams.get('hub.mode');
        const token = url.searchParams.get('hub.verify_token') || '';
        const challenge = url.searchParams.get('hub.challenge') || '';
        if (
          mode === 'subscribe' &&
          cfg.whatsAppVerifyToken &&
          token.length === cfg.whatsAppVerifyToken.length &&
          crypto.timingSafeEqual(Buffer.from(token), Buffer.from(cfg.whatsAppVerifyToken))
        ) {
          res.writeHead(200, { 'Content-Type': 'text/plain; charset=utf-8' });
          res.end(challenge);
          return;
        }
        return sendJson(res, 403, { error: 'Webhook verification token mismatch' });
      }

      // 3. Meta WhatsApp Cloud API Webhook Receiver
      if (method === 'POST' && pathname === '/webhook/whatsapp') {
        const raw = await readRawBody(req);
        const sig = req.headers['x-hub-signature-256'];
        if (!cfg.allowUnsignedLocalWebhook) {
          if (!verifyMetaSignature(raw, sig, cfg.metaAppSecret)) {
            return sendJson(res, 401, { error: 'Invalid or missing X-Hub-Signature-256' });
          }
        }
        const json = JSON.parse(raw.toString('utf8') || '{}');
        const outcome = await engine.processWhatsAppWebhook(json);
        return sendJson(res, outcome.ok ? 200 : outcome.status || 400, outcome);
      }

      // 4. Official Payment Gateway Webhook Receiver
      if (method === 'POST' && pathname === '/webhook/payment') {
        const raw = await readRawBody(req);
        const sig = req.headers['x-payment-signature'] || req.headers['x-razorpay-signature'];
        if (!cfg.allowUnsignedLocalWebhook) {
          if (!verifyPaymentHmac(raw, sig, cfg.paymentWebhookSecret)) {
            return sendJson(res, 401, { error: 'Invalid or missing payment webhook signature' });
          }
        }
        const json = JSON.parse(raw.toString('utf8') || '{}');
        const outcome = await engine.processPaymentWebhook(json);
        return sendJson(res, outcome.ok ? 200 : outcome.status || 400, outcome);
      }

      // 5. All `/api/*` Owner App endpoints require Bearer BACKEND_API_TOKEN
      if (pathname.startsWith('/api/')) {
        if (!bearerEquals(req.headers.authorization, cfg.backendApiToken)) {
          return sendJson(res, 401, { error: 'Unauthorized: invalid or missing Bearer token' });
        }

        if (method === 'GET' && pathname === '/api/setup-status') {
          return sendJson(res, 200, buildSetupDiagnostics(cfg));
        }

        if (method === 'GET' && pathname === '/api/sync') {
          return sendJson(res, 200, await engine.getDashboardSync());
        }

        if (method === 'GET' && pathname === '/api/backup/export') {
          return sendJson(res, 200, await db.exportAll());
        }

        if (method === 'GET' && pathname === '/api/menu') {
          const menu = await db.all('SELECT * FROM menu_items WHERE "isArchived" = 0 ORDER BY category ASC, name ASC');
          const auditLogs = await db.all('SELECT * FROM menu_audit_logs ORDER BY "createdAt" DESC LIMIT 100');
          const categories = [...new Set(menu.map((m) => m.category).filter(Boolean))];
          return sendJson(res, 200, { menu, categories, auditLogs });
        }

        if (method === 'POST' && pathname === '/api/menu') {
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const candidates = Array.isArray(body.items) ? body.items : [body];
          const valid = candidates.filter((m) => m && m.name && typeof m.pricePaise === 'number' && m.pricePaise > 0);
          if (valid.length === 0) {
            return sendJson(res, 400, { error: 'Valid dish name and positive pricePaise required' });
          }
          const now = Date.now();
          let insertedCount = 0;
          let updatedCount = 0;
          let lastId = 0;
          for (const item of valid) {
            const name = String(item.name).trim();
            const variantsJson = typeof item.variantsJson === 'string'
              ? item.variantsJson
              : JSON.stringify(Array.isArray(item.variants) ? item.variants : []);
            const addonsJson = typeof item.addonsJson === 'string'
              ? item.addonsJson
              : JSON.stringify(Array.isArray(item.addons) ? item.addons : []);
            const photoUrl = String(item.photoUrl || '');
            const availableUntil = item.availableUntil == null ? null : Number(item.availableUntil);
            const isArchived = item.isArchived ? 1 : 0;
            const isAvailable = item.isAvailable === false ? 0 : 1;
            const pricePaise = Math.round(item.pricePaise);

            let existing = null;
            if (item.id && Number(item.id) > 0) {
              existing = await db.get('SELECT * FROM menu_items WHERE id = ? LIMIT 1', [Number(item.id)]);
            }
            if (!existing) {
              existing = await db.get('SELECT * FROM menu_items WHERE LOWER(name) = LOWER(?) LIMIT 1', [name]);
            }

            if (!existing) {
              const ins = await db.insert(
                'menu_items',
                {
                  name,
                  description: String(item.description || ''),
                  category: String(item.category || 'Main'),
                  pricePaise,
                  isVeg: item.isVeg ? 1 : 0,
                  isAvailable,
                  prepTimeMinutes: Number(item.prepTimeMinutes || 25),
                  photoUrl,
                  variantsJson,
                  addonsJson,
                  availableUntil,
                  isArchived,
                  updatedAt: now,
                },
                { hasId: true },
              );
              lastId = ins.id;
              insertedCount++;
              await db.insert('menu_audit_logs', {
                menuItemId: lastId,
                itemName: name,
                action: 'CREATED',
                summary: `Added ${name} at ₹${pricePaise / 100}`,
                oldPricePaise: null,
                newPricePaise: pricePaise,
                actor: 'OWNER',
                createdAt: now,
              });
            } else {
              lastId = Number(existing.id);
              const changedFields = [];
              if (Number(existing.pricePaise) !== pricePaise) {
                changedFields.push(`price ₹${Number(existing.pricePaise) / 100} → ₹${pricePaise / 100}`);
              }
              if (Number(existing.isAvailable) !== isAvailable) {
                changedFields.push(isAvailable ? 'marked Available' : 'marked Unavailable');
              }
              if (existing.name !== name) {
                changedFields.push(`renamed ${existing.name} → ${name}`);
              }
              if (changedFields.length === 0) {
                changedFields.push('updated details/variants/add-ons');
              }
              await db.run(
                `UPDATE menu_items SET name = ?, description = ?, category = ?, "pricePaise" = ?, "isVeg" = ?, "isAvailable" = ?, "prepTimeMinutes" = ?, "photoUrl" = ?, "variantsJson" = ?, "addonsJson" = ?, "availableUntil" = ?, "isArchived" = ?, "updatedAt" = ? WHERE id = ?`,
                [
                  name,
                  String(item.description || ''),
                  String(item.category || 'Main'),
                  pricePaise,
                  item.isVeg ? 1 : 0,
                  isAvailable,
                  Number(item.prepTimeMinutes || 25),
                  photoUrl,
                  variantsJson,
                  addonsJson,
                  availableUntil,
                  isArchived,
                  now,
                  lastId,
                ],
              );
              updatedCount++;
              await db.insert('menu_audit_logs', {
                menuItemId: lastId,
                itemName: name,
                action: Number(existing.pricePaise) !== pricePaise ? 'PRICE_CHANGED' : 'UPDATED',
                summary: `${name}: ${changedFields.join(', ')}`,
                oldPricePaise: Number(existing.pricePaise),
                newPricePaise: pricePaise,
                actor: 'OWNER',
                createdAt: now,
              });
            }
          }
          return sendJson(res, insertedCount > 0 ? 201 : 200, { ok: true, id: lastId, insertedCount, updatedCount });
        }

        if (method === 'DELETE' && pathname.startsWith('/api/menu/')) {
          const id = Number(pathname.split('/')[3]);
          const existing = await db.get('SELECT * FROM menu_items WHERE id = ?', [id]);
          if (!existing) return sendJson(res, 404, { error: 'Dish not found' });
          await db.run('UPDATE menu_items SET "isArchived" = 1, "isAvailable" = 0, "updatedAt" = ? WHERE id = ?', [Date.now(), id]);
          await db.insert('menu_audit_logs', {
            menuItemId: id,
            itemName: existing.name,
            action: 'DELETED',
            summary: `Removed ${existing.name} from active menu`,
            oldPricePaise: Number(existing.pricePaise),
            newPricePaise: null,
            actor: 'OWNER',
            createdAt: Date.now(),
          });
          return sendJson(res, 200, { ok: true, id });
        }

        if (method === 'POST' && pathname.startsWith('/api/takeovers/') && pathname.endsWith('/action')) {
          const id = Number(pathname.split('/')[3]);
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const result = await engine.applyTakeoverAction(id, body.action, body);
          return sendJson(res, result.ok ? 200 : result.status || 400, result);
        }

        if (method === 'POST' && pathname === '/api/notifications/read-all') {
          await db.run('UPDATE owner_notifications SET "isRead" = 1, "updatedAt" = ? WHERE "isRead" = 0', [Date.now()]);
          return sendJson(res, 200, { ok: true });
        }

        if (method === 'POST' && pathname === '/api/device/fcm-token') {
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const token = String(body.token || '').trim();
          if (!token) return sendJson(res, 400, { error: 'Missing FCM token' });
          await db.upsert(
            'device_tokens',
            { token, platform: String(body.platform || 'android'), updatedAt: Date.now() },
            'token',
          );
          return sendJson(res, 200, { ok: true });
        }

        return sendJson(res, 404, { error: `Unknown API route ${method} ${pathname}` });
      }

      return sendJson(res, 404, { error: 'Not found' });
    } catch (err) {
      return sendJson(res, 500, { error: err?.message || 'Internal server error' });
    }
  });

  return { server, db, cfg, engine };
}

// Run when invoked directly via `node src/server.mjs`
const isMain = process.argv[1] && import.meta.url.endsWith(process.argv[1].replace(/\\/g, '/').split('/').pop());
if (isMain) {
  const { server, db, cfg } = await createAppServer();
  server.listen(cfg.port, '0.0.0.0', () => {
    console.log(`Sapna's Kitchen AI backend listening on :${cfg.port} (engine=${db.engine}, DRY_RUN=${cfg.dryRun})`);
  });
  const shutdown = () => {
    server.close(async () => {
      await db.close();
      process.exit(0);
    });
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}
