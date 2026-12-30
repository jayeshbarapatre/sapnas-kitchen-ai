import http from 'node:http';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import QRCode from 'qrcode';
import { buildSetupDiagnostics, loadDotEnv, normalizeIndianPhone, readConfig } from './config.mjs';
import { openDatabase } from './db.mjs';
import { bearerEquals, sendWhatsAppText, verifyMetaSignature, verifyPaymentHmac } from './integrations.mjs';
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

  async function recordSyncDelete(entityType, entityKey, ts = Date.now()) {
    if (!entityKey) return;
    const key = String(entityKey).trim();
    const existing = await db.get('SELECT * FROM sync_deletes WHERE "entityType" = ? AND "entityKey" = ?', [entityType, key]);
    if (existing) {
      await db.run('UPDATE sync_deletes SET "deletedAt" = ? WHERE "entityType" = ? AND "entityKey" = ?', [ts, entityType, key]);
    } else {
      await db.insert('sync_deletes', { entityType, entityKey: key, deletedAt: ts }, { hasId: false });
    }
  }
  async function clearSyncDelete(entityType, entityKey) {
    if (!entityKey) return;
    await db.run('DELETE FROM sync_deletes WHERE "entityType" = ? AND "entityKey" = ?', [entityType, String(entityKey).trim()]);
  }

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

      // 1a. Admin Web Dashboard UI (authentication handled via Bearer token in browser)
      if (method === 'GET' && (pathname === '/' || pathname === '/admin')) {
        const htmlPath = path.join(path.dirname(fileURLToPath(import.meta.url)), 'admin.html');
        const html = fs.readFileSync(htmlPath, 'utf8');
        res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
        res.end(html);
        return;
      }

      // 1a-1. Sapna's Kitchen SVG Logo & Favicon (Lady Chef + Chicken Leg)
      if (method === 'GET' && (pathname === '/logo.svg' || pathname === '/favicon.ico')) {
        const svgPath = path.join(path.dirname(fileURLToPath(import.meta.url)), 'logo.svg');
        const svg = fs.readFileSync(svgPath, 'utf8');
        res.writeHead(200, { 'Content-Type': 'image/svg+xml; charset=utf-8', 'Cache-Control': 'public, max-age=3600' });
        res.end(svg);
        return;
      }

      // 1a-1b. Official DaisyUI v5.8.3 Theme Tokens (light --default, dark --prefersdark, + all 35 themes)
      if (method === 'GET' && pathname === '/daisyui-themes.css') {
        const cssPath = path.join(path.dirname(fileURLToPath(import.meta.url)), 'daisyui-themes.css');
        const css = fs.readFileSync(cssPath, 'utf8');
        res.writeHead(200, { 'Content-Type': 'text/css; charset=utf-8', 'Cache-Control': 'public, max-age=3600' });
        res.end(css);
        return;
      }

      // 1a-2. Public Customer Menu & Order Page (NO login required, NO cost/profit exposed)
      if (method === 'GET' && pathname === '/menu') {
        const htmlPath = path.join(path.dirname(fileURLToPath(import.meta.url)), 'customer-menu.html');
        const thRow = await db.get("SELECT value FROM kv_settings WHERE key = 'ui.daisyTheme'");
        const initialTheme = String(thRow?.value || '').trim().toLowerCase().replace(/[^a-z0-9_-]/gi, '');
        const html = fs.readFileSync(htmlPath, 'utf8')
          .replace("const INITIAL_DAISY_THEME = '';", `const INITIAL_DAISY_THEME = '${initialTheme}';`);
        res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
        res.end(html);
        return;
      }

      // 1a-3. Public Menu JSON (strictly excludes costPaise / profit)
      if (method === 'GET' && pathname === '/api/public/menu') {
        const rows = await db.all(
          'SELECT id, name, description, category, unit, "pricePaise", "isAvailable", "photoUrl" FROM menu_items WHERE "isArchived" = 0 AND "isAvailable" = 1 ORDER BY category ASC, name ASC',
        );
        const thRow = await db.get("SELECT value FROM kv_settings WHERE key = 'ui.daisyTheme'");
        return sendJson(res, 200, { menu: rows, daisyTheme: String(thRow?.value || '').trim().toLowerCase() });
      }

      // 1a-4. Menu QR Code SVG / PNG Generator
      if (method === 'GET' && (pathname === '/api/public/menu-qr.svg' || pathname === '/api/public/menu-qr.png')) {
        const target = (url.searchParams.get('url') || `http://${req.headers.host || 'localhost'}/menu`).trim();
        if (pathname.endsWith('.svg')) {
          const svg = await QRCode.toString(target, { type: 'svg', margin: 2, width: 320 });
          res.writeHead(200, { 'Content-Type': 'image/svg+xml; charset=utf-8', 'Cache-Control': 'no-store' });
          res.end(svg);
          return;
        }
        const png = await QRCode.toBuffer(target, { type: 'png', margin: 2, width: 512 });
        res.writeHead(200, {
          'Content-Type': 'image/png',
          'Content-Disposition': 'attachment; filename="sapnas-kitchen-menu-qr.png"',
          'Cache-Control': 'no-store',
        });
        res.end(png);
        return;
      }

      // 1a-4b. Public Live Order Status (for customer confirmation screen polling — no PII exposed)
      if (method === 'GET' && pathname === '/api/public/order-status') {
        const orderNumber = String(url.searchParams.get('orderNumber') || '').trim();
        if (!orderNumber) return sendJson(res, 400, { error: 'orderNumber is required' });
        const row = await db.get('SELECT "orderNumber", status, "updatedAt" FROM orders WHERE "orderNumber" = ?', [orderNumber]);
        if (!row) return sendJson(res, 404, { error: 'Order not found' });
        return sendJson(res, 200, { ok: true, orderNumber: row.orderNumber, status: row.status, updatedAt: row.updatedAt });
      }

      // 1a-5. Public Customer Order Submission (from scanned Menu QR)
      if (method === 'POST' && pathname === '/api/public/order') {
        const raw = await readRawBody(req);
        const body = JSON.parse(raw.toString('utf8') || '{}');
        const customerName = String(body.customerName || '').trim();
        const rawDigits = String(body.customerPhone || '').replace(/\D/g, '');
        const tenDigits = rawDigits.length === 12 && rawDigits.startsWith('91') ? rawDigits.slice(2) : rawDigits;
        const phone = tenDigits.length === 10 ? `+91${tenDigits}` : '';
        const area = String(body.area || '').trim();
        const deliveryAddress = String(body.deliveryAddress || '').trim();
        const gpsLink = String(body.gpsLink || '').trim();
        const rawNotes = String(body.notes || '').trim();
        const reqItems = Array.isArray(body.items) ? body.items : [];
        if (!customerName || tenDigits.length !== 10 || !area || reqItems.length === 0) {
          return sendJson(res, 400, { error: 'Name, valid 10-digit mobile number, location/area, and at least one dish are required' });
        }
        const verifiedItems = [];
        for (const ri of reqItems) {
          const menuId = Number(ri.menuItemId);
          const rawQty = Number(ri.quantity);
          if (!Number.isFinite(rawQty) || Math.round(rawQty) < 1) {
            return sendJson(res, 400, { error: 'Item quantity must be at least 1' });
          }
          const qty = Math.min(50, Math.round(rawQty));
          const row = await db.get(
            'SELECT id, name, unit, "pricePaise" FROM menu_items WHERE id = ? AND "isArchived" = 0 AND "isAvailable" = 1 LIMIT 1',
            [menuId],
          );
          if (!row) continue;
          verifiedItems.push({ menuItemId: row.id, name: row.name, unit: row.unit || 'plate', quantity: qty, unitPricePaise: Number(row.pricePaise) });
        }
        if (verifiedItems.length === 0) {
          return sendJson(res, 400, { error: 'Selected items are currently unavailable' });
        }
        const now = Date.now();
        const subtotalPaise = verifiedItems.reduce((s, i) => s + i.unitPricePaise * i.quantity, 0);
        const totalPaise = subtotalPaise;
        const requestedDeliveryAt = body.requestedDeliveryAt ? Number(body.requestedDeliveryAt) : null;
        const fullNotes = [rawNotes, gpsLink ? `GPS: ${gpsLink}` : '', 'Via Menu QR'].filter(Boolean).join(' | ');

        const cust = await db.get('SELECT * FROM customers WHERE phone = ? LIMIT 1', [phone]);
        if (!cust) {
          await db.insert('customers', { name: customerName, phone, area, address: deliveryAddress, notes: '', createdAt: now, updatedAt: now });
        } else {
          await db.run('UPDATE customers SET name=?, area=?, address=?, "updatedAt"=? WHERE id=?',
            [customerName, area || cust.area, deliveryAddress || cust.address, now, Number(cust.id)]);
        }

        const d = new Date(now);
        const prefix = `SK-${String(d.getFullYear()).slice(2)}${String(d.getMonth() + 1).padStart(2, '0')}${String(d.getDate()).padStart(2, '0')}-`;
        const orderNumber = prefix + String(Math.floor(100 + Math.random() * 900)) + String(now).slice(-2);
        const ins = await db.insert('orders', {
          orderNumber, customerPhone: phone, customerName, deliveryAddress,
          itemsJson: JSON.stringify(verifiedItems), subtotalPaise, deliveryFeePaise: 0, totalPaise, discountPaise: 0,
          paymentMethod: 'UPI', area, notes: fullNotes, status: 'PENDING', paymentStatus: 'UNPAID', paidAmountPaise: 0,
          orderAt: now, requestedDeliveryAt, reminderMinutesBefore: 180, createdAt: now, updatedAt: now,
        });
        await db.insert('owner_notifications', {
          eventKey: `qr-order:${orderNumber}`,
          category: 'ORDERS',
          eventType: 'NEW_QR_ORDER',
          priority: 'HIGH',
          title: `New QR Order ${orderNumber}`,
          body: `${customerName} (${phone}) · ${area} · ₹${(totalPaise / 100).toFixed(0)}`,
          orderId: ins.id,
          orderNumber,
          customerPhone: phone,
          amountPaise: totalPaise,
          createdAt: now,
          updatedAt: now,
        });
        const fmtInr = (paise) => `₹${Math.round(Number(paise || 0) / 100).toLocaleString('en-IN')}`;
        const itemsWa = verifiedItems.map((i, idx) => {
          const qtyLabel = i.quantity > 1 ? `${i.quantity} × ${i.unit}` : i.unit;
          return `${idx + 1}. *${i.name}*\n   Quantity: ${qtyLabel}\n   Price: ${fmtInr(i.unitPricePaise * i.quantity)}`;
        }).join('\n\n');
        const fullAddr = [deliveryAddress, area].filter(Boolean).join(', ');
        const waLines = [
          `🍗 *SAPNA'S KITCHEN*`,
          `━━━━━━━━━━━━━━━━━━`,
          `🧾 *NEW ORDER RECEIVED*`,
          ``,
          `*Order ID:* ${orderNumber}`,
          ``,
          `👤 *CUSTOMER INFORMATION*`,
          `Name: ${customerName}`,
          `Mobile: ${phone}`,
          ``,
          `📍 *DELIVERY DETAILS*`,
          `Address: ${fullAddr || area}`,
        ];
        if (gpsLink) {
          waLines.push(`GPS Location: ${gpsLink}`);
        }
        waLines.push(
          ``,
          `🍗 *ORDER DETAILS*`,
          `━━━━━━━━━━━━━━━━━━`,
          itemsWa,
          ``,
          `━━━━━━━━━━━━━━━━━━`,
          `💰 *TOTAL BILL: ${fmtInr(totalPaise)}*`,
        );
        if (rawNotes) {
          waLines.push(
            ``,
            `📝 *SPECIAL INSTRUCTIONS*`,
            rawNotes,
          );
        }
        waLines.push(
          ``,
          `━━━━━━━━━━━━━━━━━━`,
          `❤️ Thank you for ordering!`,
          `*Sapna's Kitchen*`,
          `Fresh Food | Homemade Masala | Homemade Taste`,
        );
        const waText = waLines.join('\n');
        await sendWhatsAppText(cfg, cfg.businessWhatsAppNumber || '+918866021829', waText).catch(() => {});
        const whatsappUrl = `https://wa.me/918866021829?text=${encodeURIComponent(waText)}`;
        return sendJson(res, 201, { ok: true, id: ins.id, orderNumber, totalPaise, items: verifiedItems, whatsappUrl });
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

      // 4b. Admin Web Dashboard User ID & Password Login
      if (method === 'POST' && pathname === '/api/admin/login') {
        const raw = await readRawBody(req);
        const body = JSON.parse(raw.toString('utf8') || '{}');
        const user = String(body.username || '').trim();
        const pass = String(body.password || '');
        const userOk = user.toLowerCase() === cfg.adminUsername.toLowerCase();
        const passOk = pass.length === cfg.adminPassword.length &&
          crypto.timingSafeEqual(Buffer.from(pass, 'utf8'), Buffer.from(cfg.adminPassword, 'utf8'));
        if (!userOk || !passOk || !cfg.backendApiToken) {
          return sendJson(res, 401, { error: 'Invalid User ID or Password' });
        }
        return sendJson(res, 200, { ok: true, token: cfg.backendApiToken, username: cfg.adminUsername });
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
            const unit = String(item.unit || 'plate').trim() || 'plate';
            const costPaise = item.costPaise == null || item.costPaise === '' ? null : Math.round(Number(item.costPaise));

            let existing = null;
            if (item.id && Number(item.id) > 0) {
              existing = await db.get('SELECT * FROM menu_items WHERE id = ? LIMIT 1', [Number(item.id)]);
            }
            if (!existing) {
              existing = await db.get('SELECT * FROM menu_items WHERE LOWER(name) = LOWER(?) LIMIT 1', [name]);
            }

            if (!existing) {
              await clearSyncDelete('menu', name.toLowerCase());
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
                  unit,
                  costPaise,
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
                `UPDATE menu_items SET name = ?, description = ?, category = ?, "pricePaise" = ?, "isVeg" = ?, "isAvailable" = ?, "prepTimeMinutes" = ?, "photoUrl" = ?, "variantsJson" = ?, "addonsJson" = ?, "availableUntil" = ?, "isArchived" = ?, "unit" = ?, "costPaise" = ?, "updatedAt" = ? WHERE id = ?`,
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
                  unit,
                  costPaise,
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
          const delTs = Date.now();
          await db.run('UPDATE menu_items SET "isArchived" = 1, "isAvailable" = 0, "updatedAt" = ? WHERE id = ?', [delTs, id]);
          await recordSyncDelete('menu', String(existing.name || '').trim().toLowerCase(), delTs);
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

        if (method === 'POST' && pathname.startsWith('/api/notifications/') && pathname.endsWith('/read')) {
          const id = Number(pathname.split('/')[3]);
          if (Number.isFinite(id) && id > 0) {
            await db.run('UPDATE owner_notifications SET "isRead" = 1, "updatedAt" = ? WHERE id = ?', [Date.now(), id]);
          }
          return sendJson(res, 200, { ok: true, id });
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

        if (method === 'GET' && pathname === '/api/business/snapshot') {
          const menu = await db.all('SELECT * FROM menu_items WHERE "isArchived" = 0 ORDER BY category ASC, name ASC');
          const customers = await db.all('SELECT * FROM customers ORDER BY "updatedAt" DESC');
          const orders = await db.all('SELECT * FROM orders ORDER BY COALESCE("orderAt", "createdAt") DESC, id DESC');
          const expenses = await db.all('SELECT * FROM expenses ORDER BY "spentAt" DESC, id DESC');
          const notifications = await db.all('SELECT * FROM owner_notifications ORDER BY "createdAt" DESC LIMIT 50');
          const kvRows = await db.all("SELECT key, value FROM kv_settings WHERE key = 'porter.pickupAddress' OR key = 'ui.daisyTheme' OR key LIKE 'porter.status.%'");
          let porterPickupAddress = "Sapna's Kitchen";
          let daisyTheme = '';
          const porterStatusMap = {};
          for (const r of kvRows) {
            if (r.key === 'porter.pickupAddress' && r.value) porterPickupAddress = r.value;
            else if (r.key === 'ui.daisyTheme') daisyTheme = String(r.value || '').trim().toLowerCase();
            else if (r.key.startsWith('porter.status.')) porterStatusMap[r.key.slice('porter.status.'.length)] = r.value;
          }
          return sendJson(res, 200, { menu, customers, orders, expenses, notifications, porterPickupAddress, porterStatusMap, daisyTheme });
        }

        if (method === 'POST' && pathname === '/api/business/theme') {
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const rawTheme = String(body.theme ?? '').trim().toLowerCase();
          const theme = rawTheme === 'auto' ? '' : rawTheme;
          await db.upsert('kv_settings', { key: 'ui.daisyTheme', value: theme }, 'key');
          return sendJson(res, 200, { ok: true, theme });
        }

        if (method === 'POST' && pathname === '/api/business/porter-config') {
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const pickupAddress = String(body.pickupAddress || '').trim() || "Sapna's Kitchen";
          await db.upsert('kv_settings', { key: 'porter.pickupAddress', value: pickupAddress }, 'key');
          return sendJson(res, 200, { ok: true, pickupAddress });
        }

        if (method === 'POST' && pathname === '/api/business/sync') {
          const raw = await readRawBody(req, 4 * 1024 * 1024);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const now = Date.now();
          const delRows = await db.all('SELECT "entityType", "entityKey", "deletedAt" FROM sync_deletes');
          const delMap = new Map(delRows.map((d) => [`${d.entityType}|${d.entityKey}`, Number(d.deletedAt || 0)]));
          const isTombstoned = (type, key, updatedAt) => {
            const dAt = delMap.get(`${type}|${key}`);
            return dAt != null && dAt >= Number(updatedAt || 0);
          };

          // 1. Upsert menu items from Android app (matched by case-insensitive name)
          for (const item of (Array.isArray(body.menu) ? body.menu : [])) {
            const name = String(item.name || '').trim();
            const pricePaise = Math.round(Number(item.pricePaise || 0));
            if (!name || pricePaise <= 0) continue;
            const category = String(item.category || 'Chicken').trim() || 'Chicken';
            const unit = String(item.unit || 'plate').trim() || 'plate';
            const description = String(item.description || '');
            const isAvailable = item.isAvailable === false || item.isAvailable === 0 ? 0 : 1;
            const isArchived = item.isArchived ? 1 : 0;
            const costPaise = item.costPaise == null ? null : Math.round(Number(item.costPaise));
            const photoUrl = String(item.photoUrl || '').trim();
            const updatedAt = Number(item.updatedAt || now);
            if (isTombstoned('menu', name.toLowerCase(), updatedAt)) continue;
            const existing = await db.get('SELECT * FROM menu_items WHERE LOWER(name) = LOWER(?) LIMIT 1', [name]);
            if (!existing) {
              await db.insert('menu_items', {
                name, description, category, pricePaise, isVeg: 0, isAvailable, prepTimeMinutes: 45,
                photoUrl, variantsJson: '[]', addonsJson: '[]', availableUntil: null, isArchived,
                unit, costPaise, updatedAt,
              });
            } else if (updatedAt >= Number(existing.updatedAt || 0)) {
              await db.run(
                'UPDATE menu_items SET description=?, category=?, "pricePaise"=?, "isAvailable"=?, "isArchived"=?, unit=?, "costPaise"=?, "photoUrl"=?, "updatedAt"=? WHERE id=?',
                [description || existing.description, category, pricePaise, isAvailable, isArchived, unit, costPaise ?? existing.costPaise, photoUrl || existing.photoUrl || '', updatedAt, Number(existing.id)],
              );
            }
          }

          // 2. Upsert customers from Android app (matched by phone)
          for (const c of (Array.isArray(body.customers) ? body.customers : [])) {
            const name = String(c.name || '').trim();
            const phone = String(c.phone || '').trim();
            if (!name || !phone) continue;
            const area = String(c.area || '').trim();
            const address = String(c.address || '').trim();
            const notes = String(c.notes || '').trim();
            const updatedAt = Number(c.updatedAt || now);
            if (isTombstoned('customers', phone, updatedAt)) continue;
            const existing = await db.get('SELECT * FROM customers WHERE phone = ? LIMIT 1', [phone]);
            if (!existing) {
              await db.insert('customers', { name, phone, area, address, notes, createdAt: Number(c.createdAt || now), updatedAt });
            } else if (updatedAt >= Number(existing.updatedAt || 0)) {
              await db.run('UPDATE customers SET name=?, area=?, address=?, notes=?, "updatedAt"=? WHERE id=?',
                [name, area || existing.area, address || existing.address, notes || existing.notes, updatedAt, Number(existing.id)]);
            }
          }

          // 3. Upsert orders from Android app (matched by orderNumber)
          for (const o of (Array.isArray(body.orders) ? body.orders : [])) {
            const orderNumber = String(o.orderNumber || '').trim();
            const customerName = String(o.customerName || '').trim();
            const customerPhone = String(o.customerPhone || '').trim();
            if (!orderNumber || !customerName) continue;
            const updatedAt = Number(o.updatedAt || now);
            if (isTombstoned('orders', orderNumber, updatedAt)) continue;
            const existing = await db.get('SELECT * FROM orders WHERE "orderNumber" = ? LIMIT 1', [orderNumber]);
            const itemsJson = typeof o.itemsJson === 'string' ? o.itemsJson : JSON.stringify(o.items || []);
            if (!existing) {
              await db.insert('orders', {
                orderNumber, customerPhone, customerName,
                deliveryAddress: String(o.deliveryAddress || ''), itemsJson,
                subtotalPaise: Math.round(Number(o.subtotalPaise || 0)),
                deliveryFeePaise: Math.round(Number(o.deliveryFeePaise || 0)),
                totalPaise: Math.round(Number(o.totalPaise || 0)),
                discountPaise: Math.round(Number(o.discountPaise || 0)),
                paymentMethod: String(o.paymentMethod || 'UPI'),
                area: String(o.area || ''),
                notes: String(o.notes || ''),
                status: String(o.status || 'CONFIRMED'),
                paymentStatus: String(o.paymentStatus || 'UNPAID'),
                paidAmountPaise: Math.round(Number(o.paidAmountPaise || 0)),
                orderAt: Number(o.orderAt || now),
                requestedDeliveryAt: o.requestedDeliveryAt == null ? null : Number(o.requestedDeliveryAt),
                reminderMinutesBefore: Number(o.reminderMinutesBefore ?? 180),
                createdAt: Number(o.createdAt || now),
                updatedAt,
              });
            } else if (updatedAt >= Number(existing.updatedAt || 0)) {
              const newStatus = String(o.status || 'CONFIRMED');
              const wasPending = String(existing.status || '').toUpperCase() === 'PENDING';
              await db.run(
                `UPDATE orders SET "customerPhone"=?, "customerName"=?, "deliveryAddress"=?, "itemsJson"=?, "subtotalPaise"=?, "deliveryFeePaise"=?, "totalPaise"=?, "discountPaise"=?, "paymentMethod"=?, area=?, notes=?, status=?, "paymentStatus"=?, "paidAmountPaise"=?, "orderAt"=?, "requestedDeliveryAt"=?, "reminderMinutesBefore"=?, "updatedAt"=? WHERE id=?`,
                [
                  customerPhone, customerName, String(o.deliveryAddress || ''), itemsJson,
                  Math.round(Number(o.subtotalPaise || 0)), Math.round(Number(o.deliveryFeePaise || 0)),
                  Math.round(Number(o.totalPaise || 0)), Math.round(Number(o.discountPaise || 0)),
                  String(o.paymentMethod || 'UPI'), String(o.area || ''), String(o.notes || ''),
                  newStatus, String(o.paymentStatus || 'UNPAID'),
                  Math.round(Number(o.paidAmountPaise || 0)), Number(o.orderAt || now),
                  o.requestedDeliveryAt == null ? null : Number(o.requestedDeliveryAt),
                  Number(o.reminderMinutesBefore ?? 180), updatedAt, Number(existing.id),
                ],
              );
              if (wasPending && newStatus.toUpperCase() === 'CONFIRMED' && customerPhone) {
                const amtRs = Math.round(Number(o.totalPaise || existing.totalPaise || 0) / 100).toLocaleString('en-IN');
                const acceptMsg = `🍗 *SAPNA'S KITCHEN*\n✅ *Order Accepted!*\n\nHi ${customerName}, Sapna's Kitchen has accepted your order *${orderNumber}*!\nWe are preparing your fresh food now.\n\n💰 Total: ₹${amtRs}\n\n❤️ Fresh Food | Homemade Masala | Homemade Taste`;
                await sendWhatsAppText(cfg, customerPhone, acceptMsg).catch(() => {});
              }
            }
          }

          // 4. Upsert expenses from Android app (matched by spentAt + amountPaise + description)
          for (const e of (Array.isArray(body.expenses) ? body.expenses : [])) {
            const amountPaise = Math.round(Number(e.amountPaise || 0));
            const spentAt = Number(e.spentAt || 0);
            const description = String(e.description || '').trim();
            if (amountPaise <= 0 || !spentAt || !description) continue;
            const expKey = `${spentAt}|${amountPaise}|${description.toLowerCase()}`;
            if (isTombstoned('expenses', expKey, e.updatedAt || now)) continue;
            const existing = await db.get(
              'SELECT id FROM expenses WHERE "spentAt" = ? AND "amountPaise" = ? AND LOWER(description) = LOWER(?) LIMIT 1',
              [spentAt, amountPaise, description],
            );
            if (!existing) {
              await db.insert('expenses', {
                amountPaise, spentAt, category: String(e.category || 'Other Expenses'),
                description, paymentMethod: String(e.paymentMethod || 'CASH'),
                notes: String(e.notes || ''), createdAt: Number(e.createdAt || now), updatedAt: Number(e.updatedAt || now),
              });
            }
          }

          const menu = await db.all('SELECT * FROM menu_items WHERE "isArchived" = 0 ORDER BY category ASC, name ASC');
          const customers = await db.all('SELECT * FROM customers ORDER BY "updatedAt" DESC');
          const orders = await db.all('SELECT * FROM orders ORDER BY COALESCE("orderAt", "createdAt") DESC, id DESC');
          const expenses = await db.all('SELECT * FROM expenses ORDER BY "spentAt" DESC, id DESC');
          const deleted = {
            menu: delRows.filter((d) => d.entityType === 'menu').map((d) => d.entityKey),
            customers: delRows.filter((d) => d.entityType === 'customers').map((d) => d.entityKey),
            orders: delRows.filter((d) => d.entityType === 'orders').map((d) => d.entityKey),
            expenses: delRows.filter((d) => d.entityType === 'expenses').map((d) => d.entityKey),
          };
          return sendJson(res, 200, { ok: true, menu, customers, orders, expenses, deleted });
        }

        if (method === 'POST' && pathname === '/api/business/customers') {
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const name = String(body.name || '').trim();
          const phone = String(body.phone || '').trim();
          if (!name || !phone) return sendJson(res, 400, { error: 'Customer name and mobile are required' });
          const now = Date.now();
          const area = String(body.area || '').trim();
          const address = String(body.address || '').trim();
          const notes = String(body.notes || '').trim();
          let existing = body.id ? await db.get('SELECT * FROM customers WHERE id = ?', [Number(body.id)]) : null;
          if (!existing) existing = await db.get('SELECT * FROM customers WHERE phone = ?', [phone]);
          if (!existing) {
            const ins = await db.insert('customers', { name, phone, area, address, notes, createdAt: now, updatedAt: now });
            return sendJson(res, 201, { ok: true, id: ins.id });
          }
          await db.run('UPDATE customers SET name = ?, phone = ?, area = ?, address = ?, notes = ?, "updatedAt" = ? WHERE id = ?',
            [name, phone, area, address, notes, now, Number(existing.id)]);
          return sendJson(res, 200, { ok: true, id: Number(existing.id) });
        }

        if (method === 'DELETE' && pathname.startsWith('/api/business/customers/')) {
          const id = Number(pathname.split('/')[4]);
          const existing = await db.get('SELECT * FROM customers WHERE id = ?', [id]);
          await db.run('DELETE FROM customers WHERE id = ?', [id]);
          if (existing?.phone) await recordSyncDelete('customers', existing.phone);
          return sendJson(res, 200, { ok: true, id });
        }

        if (method === 'POST' && pathname === '/api/business/orders') {
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const customerName = String(body.customerName || '').trim();
          const customerPhone = String(body.customerPhone || '').trim();
          const items = Array.isArray(body.items) ? body.items : [];
          if (!customerName || !customerPhone || items.length === 0) {
            return sendJson(res, 400, { error: 'Customer name, mobile, and at least one item are required' });
          }
          const now = Date.now();
          const orderAt = Number(body.orderAt || now);
          const subtotalPaise = items.reduce((s, i) => s + Math.round(Number(i.unitPricePaise || 0)) * Math.max(1, Number(i.quantity || 1)), 0);
          const discountPaise = Math.max(0, Math.round(Number(body.discountPaise || 0)));
          const deliveryFeePaise = Math.max(0, Math.round(Number(body.deliveryFeePaise || 0)));
          const totalPaise = Math.max(0, subtotalPaise - discountPaise) + deliveryFeePaise;
          const paidAmountPaise = Math.max(0, Math.round(Number(body.paidAmountPaise || 0)));
          const status = String(body.status || 'CONFIRMED');
          const paymentStatus = String(body.paymentStatus || (paidAmountPaise >= totalPaise && totalPaise > 0 ? 'PAID_VERIFIED' : paidAmountPaise > 0 ? 'PARTIALLY_PAID' : 'UNPAID'));
          const paymentMethod = String(body.paymentMethod || 'UPI');
          const area = String(body.area || '').trim();
          const deliveryAddress = String(body.deliveryAddress || '').trim();
          const notes = String(body.notes || '').trim();
          const requestedDeliveryAt = body.requestedDeliveryAt ? Number(body.requestedDeliveryAt) : null;
          const reminderMinutesBefore = Number(body.reminderMinutesBefore ?? 180);

          // Upsert customer automatically
          const cust = await db.get('SELECT * FROM customers WHERE phone = ?', [customerPhone]);
          if (!cust) {
            await db.insert('customers', { name: customerName, phone: customerPhone, area, address: deliveryAddress, notes: '', createdAt: now, updatedAt: now });
          }

          if (body.id && Number(body.id) > 0) {
            const id = Number(body.id);
            await db.run(
              `UPDATE orders SET "customerPhone"=?, "customerName"=?, "deliveryAddress"=?, "itemsJson"=?, "subtotalPaise"=?, "deliveryFeePaise"=?, "totalPaise"=?, "discountPaise"=?, "paymentMethod"=?, area=?, notes=?, status=?, "paymentStatus"=?, "paidAmountPaise"=?, "orderAt"=?, "requestedDeliveryAt"=?, "reminderMinutesBefore"=?, "updatedAt"=? WHERE id=?`,
              [customerPhone, customerName, deliveryAddress, JSON.stringify(items), subtotalPaise, deliveryFeePaise, totalPaise, discountPaise, paymentMethod, area, notes, status, paymentStatus, paidAmountPaise, orderAt, requestedDeliveryAt, reminderMinutesBefore, now, id],
            );
            return sendJson(res, 200, { ok: true, id });
          }
          const d = new Date(orderAt);
          const prefix = `SK-${String(d.getFullYear()).slice(2)}${String(d.getMonth()+1).padStart(2,'0')}${String(d.getDate()).padStart(2,'0')}-`;
          const orderNumber = prefix + String(Math.floor(100 + Math.random() * 900)) + String(now).slice(-2);
          const ins = await db.insert('orders', {
            orderNumber,
            customerPhone,
            customerName,
            deliveryAddress,
            itemsJson: JSON.stringify(items),
            subtotalPaise,
            deliveryFeePaise,
            totalPaise,
            discountPaise,
            paymentMethod,
            area,
            notes,
            status,
            paymentStatus,
            paidAmountPaise,
            orderAt,
            requestedDeliveryAt,
            reminderMinutesBefore,
            createdAt: now,
            updatedAt: now,
          });
          return sendJson(res, 201, { ok: true, id: ins.id, orderNumber });
        }

        if (method === 'PATCH' && pathname.startsWith('/api/business/orders/') && pathname.endsWith('/porter-status')) {
          const id = Number(pathname.split('/')[4]);
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const porterStatus = String(body.porterStatus || '').trim().toUpperCase();
          const allowedPorter = new Set([
            'NOT_BOOKED', 'BOOKING_STARTED', 'BOOKING_CONFIRMED',
            'DRIVER_ASSIGNED', 'PICKED_UP', 'DELIVERED', 'BOOKING_FAILED',
          ]);
          if (!allowedPorter.has(porterStatus)) return sendJson(res, 400, { error: 'Invalid Porter booking status' });
          const existing = await db.get('SELECT "orderNumber" FROM orders WHERE id = ?', [id]);
          if (!existing) return sendJson(res, 404, { error: 'Order not found' });
          await db.upsert('kv_settings', {
            key: `porter.status.${existing.orderNumber}`,
            value: porterStatus,
          }, 'key');
          return sendJson(res, 200, { ok: true, id, orderNumber: existing.orderNumber, porterStatus });
        }

        if (method === 'PATCH' && pathname.startsWith('/api/business/orders/') && pathname.endsWith('/status')) {
          const id = Number(pathname.split('/')[4]);
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const status = String(body.status || '').trim().toUpperCase();
          const allowed = new Set(['PENDING', 'CONFIRMED', 'PREPARING', 'READY', 'DELIVERED', 'CANCELLED']);
          if (!allowed.has(status)) return sendJson(res, 400, { error: 'Invalid order status' });
          const existing = await db.get('SELECT * FROM orders WHERE id = ?', [id]);
          await db.run('UPDATE orders SET status = ?, "updatedAt" = ? WHERE id = ?', [status, Date.now(), id]);
          let customerNotified = false;
          if (status === 'CONFIRMED' && existing && String(existing.status || '').toUpperCase() !== 'CONFIRMED' && existing.customerPhone) {
            const amtRs = Math.round(Number(existing.totalPaise || 0) / 100).toLocaleString('en-IN');
            const acceptMsg = `🍗 *SAPNA'S KITCHEN*\n✅ *Order Accepted!*\n\nHi ${existing.customerName || 'Customer'}, Sapna's Kitchen has accepted your order *${existing.orderNumber}*!\nWe are preparing your fresh food now.\n\n💰 Total: ₹${amtRs}\n\n❤️ Fresh Food | Homemade Masala | Homemade Taste`;
            const sent = await sendWhatsAppText(cfg, existing.customerPhone, acceptMsg).catch(() => null);
            customerNotified = Boolean(sent && sent.ok !== false);
          }
          return sendJson(res, 200, { ok: true, id, status, customerNotified });
        }

        if (method === 'DELETE' && pathname.startsWith('/api/business/orders/')) {
          const id = Number(pathname.split('/')[4]);
          const existing = await db.get('SELECT * FROM orders WHERE id = ?', [id]);
          await db.run('DELETE FROM orders WHERE id = ?', [id]);
          if (existing?.orderNumber) await recordSyncDelete('orders', existing.orderNumber);
          return sendJson(res, 200, { ok: true, id });
        }

        if (method === 'POST' && pathname === '/api/business/expenses') {
          const raw = await readRawBody(req);
          const body = JSON.parse(raw.toString('utf8') || '{}');
          const amountPaise = Math.round(Number(body.amountPaise || 0));
          const description = String(body.description || '').trim();
          const category = String(body.category || 'Other Expenses').trim();
          if (amountPaise <= 0 || !description) return sendJson(res, 400, { error: 'Expense name and positive amount are required' });
          const now = Date.now();
          const spentAt = Number(body.spentAt || now);
          const paymentMethod = String(body.paymentMethod || 'CASH');
          const notes = String(body.notes || '').trim();
          if (body.id && Number(body.id) > 0) {
            const id = Number(body.id);
            await db.run('UPDATE expenses SET "amountPaise"=?, "spentAt"=?, category=?, description=?, "paymentMethod"=?, notes=?, "updatedAt"=? WHERE id=?',
              [amountPaise, spentAt, category, description, paymentMethod, notes, now, id]);
            return sendJson(res, 200, { ok: true, id });
          }
          const ins = await db.insert('expenses', { amountPaise, spentAt, category, description, paymentMethod, notes, createdAt: now, updatedAt: now });
          return sendJson(res, 201, { ok: true, id: ins.id });
        }

        if (method === 'DELETE' && pathname.startsWith('/api/business/expenses/')) {
          const id = Number(pathname.split('/')[4]);
          const existing = await db.get('SELECT * FROM expenses WHERE id = ?', [id]);
          await db.run('DELETE FROM expenses WHERE id = ?', [id]);
          if (existing) await recordSyncDelete('expenses', `${existing.spentAt}|${existing.amountPaise}|${String(existing.description || '').toLowerCase()}`);
          return sendJson(res, 200, { ok: true, id });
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
