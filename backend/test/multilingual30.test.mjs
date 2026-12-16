import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { openDatabase } from '../src/db.mjs';
import { createWorkflowEngine } from '../src/workflows.mjs';

function makeCfg() {
  return {
    businessName: "Sapna's Kitchen",
    businessWhatsAppNumber: '+918866021829',
    chefWhatsAppNumber: '+917490070723',
    pickupAddress: 'A-32, Shivshakti Society, Maninagar East, Ahmedabad',
    pickupLatitude: 22.99217718623359,
    pickupLongitude: 72.62476719215482,
    dryRun: true,
    geminiApiKey: '',
    geminiModel: 'gemini-2.5-flash-lite',
    aiConfidenceThreshold: 0.65,
    whatsAppAccessToken: '',
    whatsAppPhoneNumberId: '',
    porterApiKey: '',
    paymentWebhookSecret: '',
    upiVpa: 'sapnaskitchen@okaxis',
  };
}

function waPayload(from, name, text, wamid) {
  return {
    object: 'whatsapp_business_account',
    entry: [
      {
        changes: [
          {
            value: {
              contacts: [{ wa_id: from, profile: { name } }],
              messages: [{ id: wamid, from, type: 'text', text: { body: text } }],
            },
          },
        ],
      },
    ],
  };
}

function assertCleanTone(reply) {
  assert.doesNotMatch(reply, /\b(bhai|sir)\b/i);
  assert.doesNotMatch(reply, /[\u{1F300}-\u{1FAFF}]/u);
}

test('32 natural & multilingual WhatsApp tests (Gujarati, Roman Gujarati, Hinglish, Hindi, English, Mixed)', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-multi30-'));
  const db = await openDatabase({ dbPath: path.join(tmpDir, 'multi.db') });
  const engine = createWorkflowEngine(db, makeCfg());

  const now = Date.now();
  await db.insert('menu_items', {
    name: 'Chicken Tikka',
    description: 'Smoky boneless',
    category: 'Starters',
    pricePaise: 18000,
    isVeg: 0,
    isAvailable: 1,
    prepTimeMinutes: 20,
    updatedAt: now,
  });
  await db.insert('menu_items', {
    name: 'Chicken Dry',
    description: 'Spicy dry fry',
    category: 'Starters',
    pricePaise: 12000,
    isVeg: 0,
    isAvailable: 1,
    prepTimeMinutes: 20,
    updatedAt: now,
  });
  await db.insert('menu_items', {
    name: 'Chicken Biryani',
    description: 'Hyderabadi dum',
    category: 'Biryani',
    pricePaise: 20000,
    isVeg: 0,
    isAvailable: 1,
    prepTimeMinutes: 30,
    updatedAt: now,
  });

  let seq = 1;
  async function send(phone, name, text) {
    const res = await engine.processWhatsAppWebhook(waPayload(phone, name, text, `m_${seq++}`));
    const r = res.results?.[0]?.reply || res.results?.[0];
    if (typeof r === 'string') assertCleanTone(r);
    return r;
  }

  // Exact greeting & flow examples (1-7)
  assert.equal(await send('919111111101', 'C1', 'Hi'), 'Hi');
  assert.equal(await send('919111111102', 'C2', 'Hello'), 'Hello');
  assert.equal(await send('919111111103', 'C3', 'Good morning'), 'Good morning!');
  const r4 = await send('919111111104', 'C4', 'Kya order kar sakte hain?');
  assert.match(r4, /menu se available dishes order kar sakte hain/i);
  const r5 = await send('919111111104', 'C4', 'Menu bhejo.');
  assert.match(r5, /Chicken Tikka/);
  const r6 = await send('919111111104', 'C4', 'Chicken tikka hai?');
  assert.match(r6, /Chicken Tikka available hai/i);
  const r7 = await send('919111111104', 'C4', '2 plate kar do.');
  assert.match(r7, /2× Chicken Tikka/);

  // Hinglish (8-12)
  const r8 = await send('919111111105', 'C5', 'Aaj chicken mein kya available hai?');
  assert.match(r8, /Aaj ye chicken dishes available hain/i);
  const r9 = await send('919111111105', 'C5', 'Chicken Dry price kya hai?');
  assert.match(r9, /₹120/);
  const r10 = await send('919111111105', 'C5', '1 Chicken Biryani');
  assert.match(r10, /1× Chicken Biryani/);
  const r11 = await send('919111111105', 'C5', 'Maninagar East, Ahmedabad');
  assert.match(r11, /Reply YES to confirm/);
  const r12 = await send('919111111105', 'C5', 'Haan');
  assert.match(r12, /Order confirm ho gaya hai/);

  // Gujarati script (13-17)
  const r13 = await send('919111111106', 'C6', 'આજે શું જમવામાં મળશે?');
  assert.match(r13, /આજે અમારા મેનુમાં આ વાનગીઓ ઉપલબ્ધ છે/);
  const r14 = await send('919111111106', 'C6', 'Chicken Tikka નો ભાવ શું છે?');
  assert.match(r14, /₹180/);
  const r15 = await send('919111111106', 'C6', '2 plate moklo');
  assert.match(r15, /2× Chicken Tikka/);
  const r16 = await send('919111111106', 'C6', 'A-12 Maninagar East Ahmedabad');
  assert.match(r16, /₹360/);
  const r17 = await send('919111111106', 'C6', 'હા');
  assert.match(r17, /ઓર્ડર કન્ફર્મ થઈ ગયો છે/);

  // Hindi Devanagari (18-22)
  const r18 = await send('919111111107', 'C7', 'आज खाने में क्या मिलेगा?');
  assert.match(r18, /आज हमारे मेन्यू में ये चीज़ें उपलब्ध हैं/);
  const r19 = await send('919111111107', 'C7', 'Chicken Dry की कीमत क्या है?');
  assert.match(r19, /₹120/);
  const r20 = await send('919111111107', 'C7', '2 Chicken Dry');
  assert.match(r20, /2× Chicken Dry/);
  const r21 = await send('919111111107', 'C7', 'Shivshakti Society, Ahmedabad');
  assert.match(r21, /₹240/);
  const r22 = await send('919111111107', 'C7', 'हाँ');
  assert.match(r22, /ऑर्डर कन्फर्म हो गया है/);

  // English (23-26)
  const r23 = await send('919111111108', 'C8', 'What chicken dishes are available today?');
  assert.match(r23, /These chicken dishes are currently available/);
  const r24 = await send('919111111108', 'C8', 'Is Chicken Biryani available?');
  assert.match(r24, /Yes, Chicken Biryani is available/);
  const r25 = await send('919111111108', 'C8', '2 plates');
  assert.match(r25, /2× Chicken Biryani/);
  const r26 = await send('919111111108', 'C8', 'What can I order?');
  assert.match(r26, /Would you like to see the menu/);

  // Mixed Gujarati + English & Roman Gujarati + Language Switching (27-32)
  const r27 = await send('919111111109', 'C9', 'આજે chicken tikka available છે?');
  assert.match(r27, /હા, Chicken Tikka available છે/);
  const r28 = await send('919111111110', 'C10', 'Aaje shu jamvama malshe?');
  assert.match(r28, /Aaje amara menu ma aa dishes available che/);
  const r29 = await send('919111111110', 'C10', 'Chicken Dry ketla rupiya che?');
  assert.match(r29, /₹120/);
  const r30 = await send('919111111110', 'C10', '2 plate joiye');
  assert.match(r30, /2× Chicken Dry/);
  // Language switch mid-conversation to English:
  const r31 = await send('919111111110', 'C10', 'What is the menu?');
  assert.match(r31, /These dishes are currently available/);
  // Language switch to Hindi:
  const r32 = await send('919111111110', 'C10', 'आज खाने में क्या मिलेगा?');
  assert.match(r32, /आज हमारे मेन्यू में ये चीज़ें उपलब्ध हैं/);

  await db.close();
  fs.rmSync(tmpDir, { recursive: true, force: true });
});
