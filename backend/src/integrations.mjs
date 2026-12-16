import crypto from 'node:crypto';

export function verifyMetaSignature(rawBodyBuffer, headerSig, appSecret) {
  if (!appSecret || !headerSig) return false;
  const expected = 'sha256=' + crypto.createHmac('sha256', appSecret).update(rawBodyBuffer).digest('hex');
  const a = Buffer.from(expected, 'utf8');
  const b = Buffer.from(String(headerSig).trim(), 'utf8');
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

export function verifyPaymentHmac(rawBodyBuffer, headerSig, secret) {
  if (!secret || !headerSig) return false;
  const expected = crypto.createHmac('sha256', secret).update(rawBodyBuffer).digest('hex');
  const a = Buffer.from(expected, 'utf8');
  const b = Buffer.from(String(headerSig).trim().replace(/^sha256=/i, ''), 'utf8');
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

export function bearerEquals(authHeader, expectedToken) {
  if (!expectedToken || !authHeader) return false;
  const prefix = 'Bearer ';
  if (!authHeader.startsWith(prefix)) return false;
  const provided = authHeader.slice(prefix.length).trim();
  const a = Buffer.from(expectedToken, 'utf8');
  const b = Buffer.from(provided, 'utf8');
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

/**
 * Official Meta WhatsApp Cloud API Outbound Sender.
 * Respects cfg.dryRun so tests and unconfigured installs never fire real WhatsApp messages.
 */
export async function sendWhatsAppText(cfg, toPhoneE164, text) {
  if (cfg.dryRun) {
    return {
      ok: true,
      dryRun: true,
      status: 'DRY_RUN_LOGGED',
      messageId: `dryrun.wa.${Date.now()}`,
      error: null,
    };
  }
  if (!cfg.whatsAppAccessToken || !cfg.whatsAppPhoneNumberId) {
    return {
      ok: false,
      dryRun: false,
      status: 'NOT_CONFIGURED',
      messageId: null,
      error: 'Missing WHATSAPP_ACCESS_TOKEN or WHATSAPP_PHONE_NUMBER_ID',
    };
  }
  const url = `https://graph.facebook.com/${cfg.whatsAppGraphVersion}/${cfg.whatsAppPhoneNumberId}/messages`;
  try {
    const res = await fetch(url, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${cfg.whatsAppAccessToken}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        messaging_product: 'whatsapp',
        recipient_type: 'individual',
        to: toPhoneE164.replace(/^\+/, ''),
        type: 'text',
        text: { preview_url: true, body: text },
      }),
    });
    const json = await res.json().catch(() => ({}));
    const wamid = json?.messages?.[0]?.id || null;
    if (!res.ok || !wamid) {
      return {
        ok: false,
        dryRun: false,
        status: 'FAILED',
        messageId: null,
        error: json?.error?.message || `Meta Cloud API HTTP ${res.status}`,
      };
    }
    return { ok: true, dryRun: false, status: 'SENT', messageId: wamid, error: null };
  } catch (err) {
    return { ok: false, dryRun: false, status: 'FAILED', messageId: null, error: err?.message || 'Network error' };
  }
}

/**
 * Official Google Maps Geocoding API helper.
 * Respects cfg.dryRun and returns null safely if key is absent.
 */
export async function geocodeAddress(cfg, address) {
  if (cfg.dryRun || !cfg.googleMapsApiKey || !address || !address.trim()) {
    return null;
  }
  try {
    const url = `https://maps.googleapis.com/maps/api/geocode/json?address=${encodeURIComponent(address)}&key=${encodeURIComponent(cfg.googleMapsApiKey)}`;
    const res = await fetch(url);
    const json = await res.json().catch(() => ({}));
    const loc = json?.results?.[0]?.geometry?.location;
    if (res.ok && json?.status === 'OK' && typeof loc?.lat === 'number' && typeof loc?.lng === 'number') {
      return { lat: loc.lat, lng: loc.lng };
    }
    return null;
  } catch {
    return null;
  }
}

/**
 * Official Porter Partner Delivery API Integration.
 * Respects cfg.dryRun so tests never create real Porter bookings.
 */
export async function requestPorterBooking(cfg, order, coords = {}) {
  if (cfg.dryRun) {
    const ref = `SANDBOX-CRN-${order.id}`;
    return {
      ok: true,
      dryRun: true,
      status: 'DRY_RUN_LOGGED',
      reference: ref,
      trackingUrl: `https://porter.in/track/${ref}`,
      error: null,
    };
  }
  if (!cfg.porterApiKey) {
    return { ok: false, dryRun: false, status: 'NOT_CONFIGURED', reference: null, trackingUrl: null, error: 'Missing PORTER_API_KEY' };
  }
  try {
    const resolvedPickup = coords.pickup || (cfg.pickupLatitude && cfg.pickupLongitude ? { lat: cfg.pickupLatitude, lng: cfg.pickupLongitude } : null);
    const pickupAddr = {
      street_address1: cfg.pickupAddress,
      contact_details: { name: cfg.businessName, phone_number: cfg.businessWhatsAppNumber },
      ...(resolvedPickup ? { lat: resolvedPickup.lat, lng: resolvedPickup.lng } : {}),
    };
    const dropAddr = {
      street_address1: order.deliveryAddress,
      contact_details: { name: order.customerName, phone_number: order.customerPhone },
      ...(coords.drop ? { lat: coords.drop.lat, lng: coords.drop.lng } : {}),
    };
    const res = await fetch(`${cfg.porterBaseUrl}/v1/orders/create`, {
      method: 'POST',
      headers: {
        'x-api-key': cfg.porterApiKey,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        request_id: `sk-${order.orderNumber}-${Date.now()}`,
        pickup_details: { address: pickupAddr },
        drop_details: { address: dropAddr },
      }),
    });
    const json = await res.json().catch(() => ({}));
    const ref = json?.order_id || json?.booking_id || null;
    if (!res.ok || !ref) {
      return { ok: false, dryRun: false, status: 'FAILED', reference: null, trackingUrl: null, error: json?.message || `Porter HTTP ${res.status}` };
    }
    return {
      ok: true,
      dryRun: false,
      status: 'BOOKED',
      reference: ref,
      trackingUrl: json?.tracking_url || null,
      error: null,
    };
  } catch (err) {
    return { ok: false, dryRun: false, status: 'FAILED', reference: null, trackingUrl: null, error: err?.message || 'Porter network error' };
  }
}

/**
 * Grounded customer NLU: calls Gemini when configured & !dryRun, otherwise deterministic menu-grounded parser.
 * Never invents dishes or prices not present in `menuItems`.
 */
export async function analyzeCustomerMessage(cfg, text, menuItems, session) {
  const lower = text.trim().toLowerCase();
  if (/\b(human|manager|owner|agent|person|staff|call me|baat karni)\b/i.test(lower)) {
    return { intent: 'HUMAN_REQUEST', confidence: 0.99, needsHuman: true, items: [], address: null, customerName: null };
  }
  if (
    /^(menu|what do you have|dishes|food list|menu bhejo|menu dikhao|kya hai|rate|rates)$/i.test(lower) ||
    /\b(menu|dishes|items|price list|prices|rate card|kya milta|kya hai|non.?veg)\b/i.test(lower) ||
    /^(which|what).*(chicken|have|available|serve|sell)/i.test(lower)
  ) {
    return { intent: 'MENU_QUESTION', confidence: 0.96, needsHuman: false, items: [], address: null, customerName: null };
  }
  if (/^(hi|hello|hey|namaste|good morning|good evening)\b/i.test(lower)) {
    return { intent: 'GREETING', confidence: 0.92, needsHuman: false, items: [], address: null, customerName: null };
  }
  if (/^(yes|haan|ha|confirm|ok confirm|place order)\b/i.test(lower)) {
    return { intent: 'CONFIRM_YES', confidence: 0.95, needsHuman: false, items: [], address: null, customerName: null };
  }

  // Grounded item extractor against live menuItems
  const matchedItems = [];
  for (const item of menuItems.filter((m) => m.isAvailable)) {
    const escaped = item.name.toLowerCase().replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const qtyPrefix = new RegExp(`(\\d+)\\s*(?:x|×)?\\s*${escaped}`, 'i');
    const m = text.match(qtyPrefix);
    if (m) {
      matchedItems.push({ menuItemId: item.id, name: item.name, pricePaise: item.pricePaise, quantity: Math.min(50, Math.max(1, Number(m[1]))) });
    } else if (lower.includes(item.name.toLowerCase())) {
      matchedItems.push({ menuItemId: item.id, name: item.name, pricePaise: item.pricePaise, quantity: 1 });
    }
  }
  if (matchedItems.length > 0) {
    return { intent: 'ORDER_ITEMS', confidence: 0.9, needsHuman: false, items: matchedItems, address: null, customerName: null };
  }

  const addrMatch = text.match(/(?:address\s*:?\s*)(.{10,})/i);
  if (addrMatch || (session.stage === 'COLLECTING_ADDRESS' && text.trim().length >= 10)) {
    return { intent: 'PROVIDE_ADDRESS', confidence: 0.88, needsHuman: false, items: [], address: (addrMatch?.[1] || text).trim(), customerName: null };
  }

  if (session.stage === 'COLLECTING_NAME' && text.trim().length >= 2 && text.trim().length <= 50 && !/\d/.test(text)) {
    return { intent: 'PROVIDE_NAME', confidence: 0.85, needsHuman: false, items: [], address: null, customerName: text.trim() };
  }

  // Optional Gemini live NLU when configured & live mode enabled
  if (!cfg.dryRun && cfg.geminiApiKey) {
    try {
      const catalogText = menuItems.filter((m) => m.isAvailable).map((m) => `${m.name}: Rs ${m.pricePaise / 100}`).join(', ');
      const prompt = `Classify this restaurant WhatsApp message JSON strictly: {"intent":"GREETING|MENU_QUESTION|ORDER_ITEMS|PROVIDE_ADDRESS|CONFIRM_YES|HUMAN_REQUEST|OTHER","confidence":0.0..1.0,"needsHuman":boolean,"replyHint":string}. Menu: [${catalogText}]. Message: "${text}"`;
      const res = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${cfg.geminiModel}:generateContent?key=${encodeURIComponent(cfg.geminiApiKey)}`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ contents: [{ parts: [{ text: prompt }] }] }),
        },
      );
      if (res.ok) {
        const body = await res.json();
        const rawText = body?.candidates?.[0]?.content?.parts?.[0]?.text || '';
        const jsonMatch = rawText.match(/\{[\s\S]*\}/);
        if (jsonMatch) {
          const parsed = JSON.parse(jsonMatch[0]);
          return {
            intent: parsed.intent || 'OTHER',
            confidence: Number(parsed.confidence ?? 0.4),
            needsHuman: Boolean(parsed.needsHuman),
            items: [],
            address: null,
            customerName: null,
          };
        }
      }
    } catch {
      return { intent: 'AI_ERROR', confidence: 0.0, needsHuman: true, items: [], address: null, customerName: null, error: 'Gemini API request failed' };
    }
  }

  return { intent: 'OTHER', confidence: 0.3, needsHuman: false, items: [], address: null, customerName: null };
}

/**
 * Official FCM HTTP v1 push using Google OAuth2 Service Account JWT.
 * Never reports FCM_DELIVERED unless FCM HTTP v1 returns 2xx.
 */
export async function sendFcmPush(cfg, token, notification) {
  if (cfg.dryRun) {
    return { status: 'DRY_RUN_LOGGED', error: null };
  }
  const sa = cfg.firebaseServiceAccount;
  if (!sa) {
    return { status: 'FCM_NOT_CONFIGURED', error: 'FIREBASE_SERVICE_ACCOUNT_JSON not configured' };
  }
  try {
    const nowSec = Math.floor(Date.now() / 1000);
    const header = Buffer.from(JSON.stringify({ alg: 'RS256', typ: 'JWT' })).toString('base64url');
    const claim = Buffer.from(
      JSON.stringify({
        iss: sa.client_email,
        scope: 'https://www.googleapis.com/auth/firebase.messaging',
        aud: 'https://oauth2.googleapis.com/token',
        iat: nowSec,
        exp: nowSec + 3600,
      }),
    ).toString('base64url');
    const sign = crypto.createSign('RSA-SHA256').update(`${header}.${claim}`).sign(sa.private_key, 'base64url');
    const jwt = `${header}.${claim}.${sign}`;

    const tokenRes = await fetch('https://oauth2.googleapis.com/token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: `grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=${encodeURIComponent(jwt)}`,
    });
    const tokenJson = await tokenRes.json().catch(() => ({}));
    if (!tokenRes.ok || !tokenJson.access_token) {
      return { status: 'FCM_FAILED', error: tokenJson.error_description || 'OAuth2 token failed' };
    }

    const pushRes = await fetch(`https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${tokenJson.access_token}`, 'Content-Type': 'application/json' },
      body: JSON.stringify({
        message: {
          token,
          notification: { title: notification.title, body: notification.body },
          android: { priority: notification.priority === 'CRITICAL' ? 'HIGH' : 'NORMAL' },
          data: {
            eventKey: String(notification.eventKey || ''),
            eventType: String(notification.eventType || ''),
            orderNumber: String(notification.orderNumber || ''),
            customerPhone: String(notification.customerPhone || ''),
          },
        },
      }),
    });
    if (!pushRes.ok) {
      const errBody = await pushRes.text().catch(() => '');
      return { status: 'FCM_FAILED', error: `FCM HTTP ${pushRes.status}: ${errBody.slice(0, 120)}` };
    }
    return { status: 'FCM_QUEUED', error: null };
  } catch (err) {
    return { status: 'FCM_FAILED', error: err?.message || 'FCM transport error' };
  }
}
