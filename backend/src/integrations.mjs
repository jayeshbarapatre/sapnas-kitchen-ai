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
export function isMenuItemOrderable(item, now = Date.now()) {
  if (!item || !item.isAvailable || item.isArchived) return false;
  if (item.availableUntil != null && Number(item.availableUntil) > 0 && Number(item.availableUntil) < now) {
    return false;
  }
  return true;
}

export function parseJsonSafe(raw, fallback = []) {
  try {
    const v = JSON.parse(raw || '[]');
    return Array.isArray(v) ? v : fallback;
  } catch {
    return fallback;
  }
}

function normalizeDishText(s) {
  return String(s || '')
    .toLowerCase()
    .replace(/\b(chiken|chickn|chkn|chikn)\b/g, 'chicken')
    .replace(/\b(briyani|biriyani|birani)\b/g, 'biryani')
    .replace(/\b(tika|tikkaa)\b/g, 'tikka')
    .replace(/\b(masla|masalla)\b/g, 'masala')
    .replace(/\b(buter|btter)\b/g, 'butter')
    .replace(/\b(tandori|tanduri)\b/g, 'tandoori')
    .replace(/\b(kebab|kabab)\b/g, 'kabab')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function levenshtein(a, b) {
  const m = a.length;
  const n = b.length;
  if (m === 0) return n;
  if (n === 0) return m;
  const dp = Array.from({ length: m + 1 }, (_, i) => [i]);
  for (let j = 1; j <= n; j++) dp[0][j] = j;
  for (let i = 1; i <= m; i++) {
    for (let j = 1; j <= n; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      dp[i][j] = Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost);
    }
  }
  return dp[m][n];
}

function wordMatches(qWord, targetWord) {
  if (qWord === targetWord) return true;
  if (qWord.length >= 4 && targetWord.length >= 4 && levenshtein(qWord, targetWord) <= 2) return true;
  return false;
}

function parseHinglishNumber(token) {
  const map = { ek: 1, one: 1, do: 2, two: 2, teen: 3, three: 3, char: 4, four: 4, paanch: 5, five: 5 };
  if (/^\d+$/.test(token)) return Math.min(50, Math.max(1, Number(token)));
  return map[token] || null;
}

export function extractCookingNote(text) {
  const matches = [];
  const lower = String(text || '').toLowerCase();
  if (/\b(extra spicy|zyada spicy|bahut teekha|full spicy)\b/i.test(lower) || /(ज्यादा तीखा|વધુ તીખું)/.test(lower)) matches.push('Extra spicy');
  else if (/\b(less spicy|kam spicy|kam mirchi|not spicy|mild)\b/i.test(lower) || /(कम मिर्च|कम तीखा|ઓછું તીખું)/.test(lower)) matches.push('Less spicy');
  else if (/\b(thoda spicy|spicy|teekha|chatpata)\b/i.test(lower) || /(तीखा|स्पाइसी|તીખું)/.test(lower)) matches.push('Spicy');
  if (/\b(no onion|bina pyaz)\b/i.test(lower) || /(बिना प्याज|ડુંગળી વગર)/.test(lower)) matches.push('No onion');
  if (/\b(no garlic|bina lehsun)\b/i.test(lower) || /(बिना लहसुन|લસણ વગર)/.test(lower)) matches.push('No garlic');
  if (/\b(boneless)\b/i.test(lower)) matches.push('Boneless');
  if (/\b(extra gravy|gravy zyada)\b/i.test(lower)) matches.push('Extra gravy');
  return matches.join(', ');
}

function findBestVariant(item, clauseLower) {
  const variants = parseJsonSafe(item.variantsJson, []);
  for (const v of variants) {
    if (v?.name && clauseLower.includes(String(v.name).toLowerCase())) {
      return { variantName: String(v.name), pricePaise: Number(v.pricePaise || item.pricePaise) };
    }
  }
  return { variantName: null, pricePaise: Number(item.pricePaise) };
}

function matchDishesInClauses(text, availableItems, allMenuItems = availableItems) {
  const clauses = String(text || '')
    .split(/(?:,|\band\b|\baur\b|&|\+|\n)+/i)
    .map((c) => c.trim())
    .filter(Boolean);

  const matchedItems = [];
  const ambiguousMatches = [];
  const unavailableMatches = [];

  for (const rawClause of clauses) {
    const norm = normalizeDishText(rawClause);
    if (!norm) continue;
    const words = norm.split(' ');
    let qty = 1;
    let qtyConsumed = false;
    for (let i = 0; i < words.length; i++) {
      const n = parseHinglishNumber(words[i]);
      if (n != null) {
        qty = n;
        qtyConsumed = true;
        break;
      }
    }

    // Check if the clause explicitly names a currently unavailable dish (never substitute another dish!)
    const unavailableExplicit = allMenuItems
      .filter((m) => !isMenuItemOrderable(m))
      .find((m) => norm.includes(normalizeDishText(m.name)));
    if (unavailableExplicit) {
      unavailableMatches.push(unavailableExplicit);
      continue;
    }

    const exactMatches = availableItems.filter((item) => norm.includes(normalizeDishText(item.name)));
    if (exactMatches.length > 0) {
      const sorted = [...exactMatches].sort((a, b) => b.name.length - a.name.length);
      const chosen = sorted[0];
      const v = findBestVariant(chosen, rawClause.toLowerCase());
      matchedItems.push({
        menuItemId: chosen.id,
        name: chosen.name,
        variant: v.variantName,
        pricePaise: v.pricePaise,
        quantity: qty,
      });
      continue;
    }

    const filler = new Set(['muje', 'mujhe', 'chahiye', 'do', 'bhej', 'bhejo', 'lena', 'hai', 'please', 'pls', 'plate', 'plates', 'pack', 'order', 'karo', 'kardo', 'want', 'i', 'need', 'give', 'me', 'ka', 'ke', 'ki', 'price', 'rate', 'kya']);
    const queryWords = words.filter((w) => !filler.has(w) && !(qtyConsumed && parseHinglishNumber(w) != null));
    if (queryWords.length === 0) continue;

    const scored = [];
    for (const item of availableItems) {
      const itemWords = normalizeDishText(item.name).split(' ');
      let hits = 0;
      for (const qw of queryWords) {
        if (itemWords.some((iw) => wordMatches(qw, iw))) hits++;
      }
      if (hits > 0) {
        scored.push({ item, hits, ratio: hits / itemWords.length });
      }
    }
    scored.sort((a, b) => b.hits - a.hits || b.ratio - a.ratio);
    if (scored.length > 0) {
      const top = scored[0];
      const tied = queryWords.length === 1
        ? scored.filter((s) => s.hits === top.hits)
        : scored.filter((s) => s.hits === top.hits && Math.abs(s.ratio - top.ratio) < 0.01);
      if (tied.length > 1 && top.ratio < 0.99) {
        for (const t of tied) {
          if (!ambiguousMatches.some((x) => x.id === t.item.id)) ambiguousMatches.push(t.item);
        }
      } else if (top.ratio >= 0.5 || top.hits >= 2) {
        const v = findBestVariant(top.item, rawClause.toLowerCase());
        matchedItems.push({
          menuItemId: top.item.id,
          name: top.item.name,
          variant: v.variantName,
          pricePaise: v.pricePaise,
          quantity: qty,
        });
      }
    }
  }

  return { matchedItems, ambiguousMatches, unavailableMatches };
}

export function detectCustomerLanguage(text, prevLang = 'en') {
  const s = String(text || '').trim();
  if (!s) return prevLang || 'en';
  const hasGu = /[\u0A80-\u0AFF]/.test(s);
  const hasHi = /[\u0900-\u097F]/.test(s);
  if (hasGu) return 'gu';
  if (hasHi) return 'hi';

  const lower = s.toLowerCase();
  // Roman Gujarati markers (distinct from Hinglish)
  if (/\b(chhe|che|shu|su|ketla|ketli|ketlu|moklo|joiye|aaje|jamvama|jamvanu|malshe|malse|mangavva|mangavu|nathi|avse|kem cho|khabar|kari shakay|bhejo ne|apjo|aapjo)\b/i.test(lower)) {
    return 'gu_roman';
  }
  // Hinglish markers
  if (/\b(hai|hain|kya|kaise|kahan|kaha|chahiye|bhejo|kar|karo|kardo|milega|milta|kitna|kitne|kitni|mein|me|aur|nahi|haan|hanji|aaj|rakhna|thoda|kam|zyada|sakte|dikhao|khana|baat|karni|hata|hatao|lagta|lagegi)\b/i.test(lower)) {
    return 'hinglish';
  }
  // Clear English markers
  if (/\b(what|which|how|menu|order|price|prices|available|today|hello|hi|hey|good|morning|evening|afternoon|please|cancel|status|delivery|chicken|would|like|can|could|want|plate|plates)\b/i.test(lower)) {
    return 'en';
  }
  return prevLang || 'en';
}

function exactGreetingReply(text, lang) {
  const lower = String(text || '').trim().replace(/[.!?]+$/, '').toLowerCase();
  if (lower === 'hi' || lower === 'hii' || lower === 'hiii') return 'Hi';
  if (lower === 'hello' || lower === 'helo') return 'Hello';
  if (lower === 'hey') return 'Hey';
  if (lower === 'good morning') return 'Good morning!';
  if (lower === 'good afternoon') return 'Good afternoon!';
  if (lower === 'good evening') return 'Good evening!';
  if (lower === 'namaste' || lower === 'namaskar') return lang === 'hi' ? 'नमस्ते!' : 'Namaste!';
  if (lower === 'kem cho') return 'Majama!';
  if (lower === 'હેલો' || lower === 'નમસ્તે') return text.trim();
  if (lower === 'नमस्ते' || lower === 'हेलो') return text.trim();
  return lang === 'gu' ? 'નમસ્તે' : lang === 'hi' ? 'नमस्ते' : 'Hello';
}

export async function analyzeCustomerMessage(cfg, text, menuItems, session = {}, recentMessages = []) {
  const lower = text.trim().toLowerCase();
  const availableItems = menuItems.filter((m) => isMenuItemOrderable(m));
  const cookingNote = extractCookingNote(text);
  const lang = detectCustomerLanguage(text, session.language || 'en');

  // Self-correction: "Nahi, 2 nahi 3 plate", "2 nahi 3", "sorry 3 kar do"
  const selfCorrectMatch = lower.match(/(?:\d+|ek|do|teen|char|paanch)\s*(?:nahi|nai|not)\s*,?\s*(\d+|ek|do|teen|char|paanch)/i);
  if (selfCorrectMatch) {
    const correctedQty = parseHinglishNumber(selfCorrectMatch[1]) || 1;
    const { matchedItems } = matchDishesInClauses(text, availableItems, menuItems);
    const targetId = matchedItems[0]?.menuItemId || session.pendingDishId || session.lastDishId || session.items?.[session.items.length - 1]?.menuItemId;
    const targetDish = availableItems.find((m) => Number(m.id) === Number(targetId));
    if (targetDish) {
      const v = findBestVariant(targetDish, lower);
      return {
        intent: 'ORDER_ITEMS',
        lang,
        replaceQty: true,
        confidence: 0.94,
        needsHuman: false,
        items: [{ menuItemId: targetDish.id, name: targetDish.name, variant: v.variantName, pricePaise: v.pricePaise, quantity: correctedQty }],
        address: null,
        customerName: null,
        cookingNote,
      };
    }
  }

  // Anaphoric increment: "Usme ek aur add karo", "Ek aur add karo", "Add 1 more"
  if (/\b(usme|ek aur|aur add|1 more|one more)\b/i.test(lower) && (session.items?.length > 0 || session.lastDishId)) {
    const targetId = session.items?.[session.items.length - 1]?.menuItemId || session.lastDishId;
    const targetDish = availableItems.find((m) => Number(m.id) === Number(targetId));
    if (targetDish) {
      const qtyMatch = lower.match(/\b(\d+|ek|one|do|two|teen)\b/i);
      const addQty = qtyMatch ? (parseHinglishNumber(qtyMatch[1]) || 1) : 1;
      return {
        intent: 'ORDER_ITEMS',
        lang,
        replaceQty: false,
        confidence: 0.92,
        needsHuman: false,
        items: [{ menuItemId: targetDish.id, name: targetDish.name, variant: null, pricePaise: Number(targetDish.pricePaise), quantity: addQty }],
        address: null,
        customerName: null,
        cookingNote,
      };
    }
  }

  // Anaphoric reference: "Wahi wala", "Wahi wala 2 plate", "Same"
  if (/\b(wahi wala|wahi|same dish|that one)\b/i.test(lower) && session.lastDishId) {
    const targetDish = availableItems.find((m) => Number(m.id) === Number(session.lastDishId));
    if (targetDish) {
      const qtyMatch = lower.match(/\b(\d+|ek|do|teen|char|paanch)\b/i);
      if (qtyMatch) {
        const qty = parseHinglishNumber(qtyMatch[1]) || 1;
        return {
          intent: 'ORDER_ITEMS',
          lang,
          confidence: 0.91,
          needsHuman: false,
          items: [{ menuItemId: targetDish.id, name: targetDish.name, variant: null, pricePaise: Number(targetDish.pricePaise), quantity: qty }],
          address: null,
          customerName: null,
          cookingNote,
        };
      }
      return {
        intent: 'DISH_SELECTION_NO_QTY',
        lang,
        confidence: 0.91,
        needsHuman: false,
        items: [{ menuItemId: targetDish.id, name: targetDish.name, variant: null, pricePaise: Number(targetDish.pricePaise), quantity: 1 }],
        address: null,
        customerName: null,
        cookingNote,
      };
    }
  }

  if (/\b(human|manager|owner|agent|person|staff|call me|baat karni|insaan|aadmi)\b/i.test(lower) || /(માણસ|વાત કરવી|इंसान|बात करनी)/.test(lower)) {
    return { intent: 'HUMAN_REQUEST', lang, confidence: 0.99, needsHuman: true, items: [], address: null, customerName: null, cookingNote };
  }

  if (/\b(cancel|cancel karna|nahi chahiye|mat bhejo|order cancel|band karo)\b/i.test(lower) || /(રદ|કેન્સલ|नहीं चाहिए|रद्द|कैंसल)/.test(lower)) {
    return { intent: 'CANCEL_ORDER', lang, confidence: 0.96, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  if (/\b(location|location bhejo|dukaan kahan|shop address|restaurant address|kahan hai aapki|maps link)\b/i.test(lower) || /(દુકાન ક્યાં|લોકેશન|दुकान कहाँ|लोकेशन)/.test(lower)) {
    return { intent: 'LOCATION_REQUEST', lang, confidence: 0.95, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  if (/\b(parcel|takeaway|take away|pickup|pick up|khud lene)\b/i.test(lower) || /(પાર્સલ|पार्सल)/.test(lower)) {
    return { intent: 'TAKEAWAY_PARCEL', lang, confidence: 0.94, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  if (/\b(aur dikhao|aur kya hai|baki kya hai|show more|more items|more dishes|anything else)\b/i.test(lower) || /(બીજું શું|और दिखाओ|बाकी क्या)/.test(lower)) {
    return { intent: 'SHOW_MORE_MENU', lang, confidence: 0.94, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  if (/\b(order status|status|kaha pahuncha|kahan hai|track|kab tak aayega)\b/i.test(lower) || /(ક્યાં પહોંચ્યું|સ્ટેટસ|कहाँ पहुंचा)/.test(lower)) {
    return { intent: 'ORDER_STATUS', lang, confidence: 0.94, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  if (/\b(delivery|kitni der|kitna time|delivery charge|deliver karte|shipping)\b/i.test(lower) || /(કેટલી વાર|ડિલિવરી|कितनी देर)/.test(lower)) {
    return { intent: 'DELIVERY_QUESTION', lang, confidence: 0.92, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  if (/\b(remove|hata|hatao|delete|nikal|કાઢી નાખો|हटा दो)\b/i.test(lower) && session.items?.length > 0) {
    const { matchedItems } = matchDishesInClauses(text, availableItems);
    return { intent: 'REMOVE_ITEMS', lang, confidence: 0.92, needsHuman: false, items: matchedItems, address: null, customerName: null, cookingNote };
  }

  // Exact short greetings (match greeting naturally, no full menu dump, no "bhai"/"sir"/emojis)
  if (/^(hi|hii+|hello|helo|hey|namaste|namaskar|kem cho|good morning|good afternoon|good evening|नमस्ते|हेलो|હેલો|નમસ્તે)[.!?]*$/i.test(lower)) {
    return {
      intent: 'GREETING',
      lang,
      exactReply: exactGreetingReply(text, lang),
      confidence: 0.98,
      needsHuman: false,
      items: [],
      address: null,
      customerName: null,
      cookingNote,
    };
  }

  // "Kya order kar sakte hain?" / "What can I order?" / "Shu order kari shakay?"
  if (/\b(kya order kar|what can i order|what can we order|shu order kari|su order kari)\b/i.test(lower) || /(क्या ऑर्डर कर|શું ઓર્ડર કરી)/.test(lower)) {
    return { intent: 'CAN_ORDER_QUESTION', lang, confidence: 0.95, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  if (/\b(price|rate|kitne ka|kitna hai|cost|kitne ki|kitne ke|ketla|ketli|total|bill|kitna hua)\b/i.test(lower) || /(ભાવ|કિંમત|દाम|कीमत|कितने का|कितने की)/.test(lower)) {
    const { matchedItems } = matchDishesInClauses(text, availableItems);
    return {
      intent: 'PRICE_QUESTION',
      lang,
      confidence: 0.95,
      needsHuman: false,
      items: matchedItems,
      address: null,
      customerName: null,
      cookingNote,
    };
  }

  if (
    /^(menu|what do you have|dishes|food list|menu bhejo|menu dikhao|kya hai|rate|rates|મેનુ|मेन्यू)[.!?]*$/i.test(lower) ||
    /\b(menu|dishes|items|price list|prices|rate card|kya milta|kya kya|kya hai|milega|malshe|malse|jamvama|jamvanu|available today|available hai)\b/i.test(lower) ||
    /(મેનુ|વાનગીઓ|મળશે|ખાવામાં|જમવામાં|मेन्यू|खाने में|मिलेगा|उपलब्ध)/.test(lower) ||
    /^(which|what).*(chicken|veg|starter|curry|biryani|rice|have|available|serve|sell)/i.test(lower)
  ) {
    // Check if asking about a SPECIFIC dish availability (e.g. "Chicken tikka hai?" or "આજે chicken tikka available છે?")
    const { matchedItems, unavailableMatches } = matchDishesInClauses(text, availableItems, menuItems);
    if (unavailableMatches.length > 0 && matchedItems.length === 0) {
      return { intent: 'UNAVAILABLE_DISH', lang, confidence: 0.95, needsHuman: false, items: [], unavailableMatches, address: null, customerName: null, cookingNote };
    }
    if (matchedItems.length === 1 && !/\b(menu|rate card|price list|मेन्यू|મેનુ)\b/i.test(lower)) {
      return { intent: 'DISH_AVAILABILITY_QUESTION', lang, confidence: 0.95, needsHuman: false, items: matchedItems, address: null, customerName: null, cookingNote };
    }
    const categories = [...new Set(availableItems.map((m) => String(m.category || '').toLowerCase()).filter(Boolean))];
    const filterWord = ['chicken', 'veg', 'non-veg', 'starter', 'starters', 'curry', 'curries', 'biryani', 'rice', 'combo', 'combos']
      .find((w) => lower.includes(w)) || categories.find((c) => lower.includes(c)) || null;
    return { intent: 'MENU_QUESTION', lang, confidence: 0.96, needsHuman: false, items: [], categoryFilter: filterWord, address: null, customerName: null, cookingNote };
  }

  if (/^(nahi bas|bas|bas itna|bas itna hi|no more|nothing else|that'?s all|thats all|done adding|no|nahi|ના|નહીં|नहीं|बस इतना ही)[.!?]*$/i.test(lower) && session.items?.length > 0) {
    return { intent: 'NO_MORE_ITEMS', lang, confidence: 0.95, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  if (/^(yes|haan|ha|hanji|ji haan|confirm|ok confirm|place order|done|bhej do confirm)[.!?]*$/i.test(lower) || /^(હા|हाँ|जी हाँ)[.!?]*$/.test(lower)) {
    if (session.stage === 'AWAITING_CONFIRMATION' && session.items?.length > 0 && (session.address || session.orderType === 'TAKEAWAY')) {
      return { intent: 'CONFIRM_YES', lang, confidence: 0.96, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
    }
    if (session.stage === 'OFFERED_MENU') {
      return { intent: 'MENU_QUESTION', lang, confidence: 0.95, needsHuman: false, items: [], categoryFilter: null, address: null, customerName: null, cookingNote };
    }
  }

  const { matchedItems, ambiguousMatches, unavailableMatches } = matchDishesInClauses(text, availableItems, menuItems);
  if (unavailableMatches.length > 0 && matchedItems.length === 0) {
    return { intent: 'UNAVAILABLE_DISH', lang, confidence: 0.94, needsHuman: false, items: [], unavailableMatches, address: null, customerName: null, cookingNote };
  }
  const isReplaceQty = /\b(make it|change to|sirf|only|kar do|kardo|update to)\b/i.test(lower);
  if (matchedItems.length > 0) {
    const isInterestOnly = /\b(achha lagta|pasand|soch raha|soch rahi|try karna|dekhna tha|interested|looks good)\b/i.test(lower);
    const hasExplicitQty = /\b(\d+|ek|do|teen|char|paanch|plate|plates|pack|kar|kardo|bhej|bhejo|moklo|chahiye|want|order|make)\b/i.test(lower);
    if (isInterestOnly && !/\b(\d+|plate|plates|bhej|order|kar)\b/i.test(lower)) {
      return { intent: 'DISH_INTEREST', lang, confidence: 0.9, needsHuman: false, items: matchedItems, address: null, customerName: null, cookingNote };
    }
    if (!hasExplicitQty) {
      if (/\?/.test(text) || /\b(che|chhe|hai|available|छै|છે|है)\b/i.test(lower)) {
        return { intent: 'DISH_AVAILABILITY_QUESTION', lang, confidence: 0.94, needsHuman: false, items: matchedItems, address: null, customerName: null, cookingNote };
      }
      if (matchedItems.length === 1 && lower.split(/\s+/).length <= 3) {
        return { intent: 'DISH_SELECTION_NO_QTY', lang, confidence: 0.92, needsHuman: false, items: matchedItems, address: null, customerName: null, cookingNote };
      }
    }
    return { intent: 'ORDER_ITEMS', lang, replaceQty: isReplaceQty, confidence: 0.91, needsHuman: false, items: matchedItems, address: null, customerName: null, cookingNote };
  }
  if (ambiguousMatches.length > 1) {
    return { intent: 'AMBIGUOUS_DISH', lang, confidence: 0.85, needsHuman: false, items: [], ambiguousMatches, address: null, customerName: null, cookingNote };
  }

  const targetDishId = session.pendingDishId || session.lastDishId;
  if (targetDishId) {
    const remembered = availableItems.find((m) => Number(m.id) === Number(targetDishId));
    if (remembered) {
      const bareNum = lower.match(/^(\d+|ek|do|teen|char|paanch)[.!?]*$/i);
      const qtyMatch = bareNum || lower.match(/\b(\d+|ek|do|teen|char|paanch)\s*(?:plate|plates|pack|piece|pcs|bhej|chahiye|kar|kardo|moklo|joiye)?\b/i);
      if (bareNum || (qtyMatch && /\b(plate|plates|pack|bhej|chahiye|de do|dedo|kar|kardo|moklo|joiye|order|lelo)\b/i.test(lower))) {
        const qty = parseHinglishNumber(qtyMatch[1]) || 1;
        const v = findBestVariant(remembered, lower);
        return {
          intent: 'ORDER_ITEMS',
          lang,
          confidence: 0.9,
          needsHuman: false,
          items: [{ menuItemId: remembered.id, name: remembered.name, variant: v.variantName, pricePaise: v.pricePaise, quantity: qty }],
          address: null,
          customerName: null,
          cookingNote,
        };
      }
    }
  }

  if (cookingNote && session.items?.length > 0) {
    return { intent: 'COOKING_NOTE', lang, confidence: 0.9, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
  }

  const addrMatch = text.match(/(?:address\s*:?\s*)(.{10,})/i);
  if (addrMatch || (session.stage === 'COLLECTING_ADDRESS' && text.trim().length >= 10)) {
    return { intent: 'PROVIDE_ADDRESS', lang, confidence: 0.88, needsHuman: false, items: [], address: (addrMatch?.[1] || text).trim(), customerName: null, cookingNote };
  }

  if (session.stage === 'COLLECTING_NAME' && text.trim().length >= 2 && text.trim().length <= 50 && !/\d/.test(text)) {
    return { intent: 'PROVIDE_NAME', lang, confidence: 0.85, needsHuman: false, items: [], address: null, customerName: text.trim(), cookingNote };
  }

  if (!cfg.dryRun && cfg.geminiApiKey) {
    try {
      const catalogText = availableItems
        .map((m) => `${m.name} (${m.category}): Rs ${m.pricePaise / 100}`)
        .join(', ');
      const historyText = recentMessages
        .slice(-8)
        .map((m) => `${m.direction === 'INCOMING' ? 'Customer' : 'AI'}: ${m.body}`)
        .join('\n');
      const prompt = `You are a natural restaurant staff member for ${cfg.businessName} (Pure Non-Veg).
STRICT RULES:
1. Reply in the customer's language (${lang}: gu=Gujarati script, gu_roman=Roman Gujarati, hi=Hindi Devanagari, hinglish=Roman Hindi, en=English).
2. NEVER add "bhai", "sir", or emojis.
3. Keep replies short, natural, and ask only ONE question at a time.
4. NEVER invent dishes or prices. Use ONLY these exact dishes: [${catalogText}].
5. Do NOT dump the whole menu unless the customer asked for it.
Recent chat:
${historyText || '(new conversation)'}
Last dish discussed: ${session.lastDishName || 'none'}. Current cart: ${JSON.stringify(session.items || [])}.
Return JSON strictly: {"intent":"GREETING|MENU_QUESTION|PRICE_QUESTION|ORDER_ITEMS|PROVIDE_ADDRESS|CONFIRM_YES|CANCEL_ORDER|HUMAN_REQUEST|OTHER","items":[{"name":"exact dish name from menu","quantity":1}],"cookingNote":"","address":null,"naturalReply":"your short reply in customer language","confidence":0.0..1.0,"needsHuman":false}.
Customer message: "${text}"`;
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
          const groundedItems = [];
          for (const gi of Array.isArray(parsed.items) ? parsed.items : []) {
            const found = availableItems.find((m) => normalizeDishText(m.name) === normalizeDishText(gi?.name || ''));
            if (found) {
              groundedItems.push({
                menuItemId: found.id,
                name: found.name,
                variant: null,
                pricePaise: Number(found.pricePaise),
                quantity: Math.min(50, Math.max(1, Number(gi.quantity || 1))),
              });
            }
          }
          return {
            intent: groundedItems.length > 0 ? 'ORDER_ITEMS' : parsed.intent || 'OTHER',
            lang,
            naturalReply: parsed.naturalReply ? String(parsed.naturalReply).replace(/[\u{1F300}-\u{1FAFF}]/gu, '').trim() : null,
            confidence: Number(parsed.confidence ?? 0.7),
            needsHuman: Boolean(parsed.needsHuman),
            items: groundedItems,
            address: parsed.address ? String(parsed.address) : null,
            customerName: null,
            cookingNote: parsed.cookingNote || cookingNote,
          };
        }
      }
    } catch {
      return { intent: 'AI_ERROR', lang, confidence: 0.0, needsHuman: true, items: [], address: null, customerName: null, error: 'Gemini API request failed' };
    }
  }

  return { intent: 'OTHER', lang, confidence: 0.3, needsHuman: false, items: [], address: null, customerName: null, cookingNote };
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
