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
    pickupAddress: 'A-32, Shivshakti Society, Maninagar East, Ahmedabad, Gujarat 380008, India',
    pickupLatitude: 22.99217718623359,
    pickupLongitude: 72.62476719215482,
    googleMapsUrl: 'https://www.google.com/maps?cid=3110263210559690984',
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

test('50 additional multi-turn context reasoning tests (corrections, references, interest vs order, context switches)', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-reason50-'));
  const db = await openDatabase({ dbPath: path.join(tmpDir, 'reason50.db') });
  const engine = createWorkflowEngine(db, makeCfg());

  const now = Date.now();
  await db.insert('menu_items', { name: 'Chicken Tikka', description: 'Smoky tandoori', category: 'Chicken', pricePaise: 18000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 20, updatedAt: now });
  await db.insert('menu_items', { name: 'Chicken Dry', description: 'Spicy dry fry', category: 'Chicken', pricePaise: 12000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 20, updatedAt: now });
  await db.insert('menu_items', { name: 'Chicken Chilli Dry', description: 'Chilli fry', category: 'Chicken', pricePaise: 16000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 20, updatedAt: now });
  await db.insert('menu_items', { name: 'Chicken Biryani', description: 'Hyderabadi dum', category: 'Biryani', pricePaise: 20000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 30, updatedAt: now });
  await db.insert('menu_items', { name: 'Butter Chicken', description: 'Rich gravy', category: 'Curries', pricePaise: 24000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 25, updatedAt: now });

  let seq = 1;
  async function send(phone, name, text) {
    const res = await engine.processWhatsAppWebhook(waPayload(phone, name, text, `r_${seq++}`));
    return res.results?.[0]?.reply || res.results?.[0];
  }

  // C1 (1-8): Self-correction "Nahi, 2 nahi 3 plate" + "Usme ek aur add karo" + address + confirm
  assert.equal(await send('919300000001', 'R1', 'Hi'), 'Hi');
  assert.match(await send('919300000001', 'R1', 'Chicken Tikka hai?'), /available hai/i);
  assert.match(await send('919300000001', 'R1', '2'), /2× Chicken Tikka/);
  assert.match(await send('919300000001', 'R1', 'Nahi, 2 nahi 3 plate'), /3× Chicken Tikka/);
  assert.match(await send('919300000001', 'R1', 'Usme ek aur add karo'), /4× Chicken Tikka/);
  assert.match(await send('919300000001', 'R1', 'Nahi bas'), /delivery address/i);
  assert.match(await send('919300000001', 'R1', 'B-12 Maninagar East, Ahmedabad'), /₹720/);
  assert.match(await send('919300000001', 'R1', 'Haan'), /Order confirm ho gaya hai/i);

  // C2 (9-15): "Pehle wala cancel karo" after confirmed order + start fresh with "Wahi wala"
  assert.match(await send('919300000001', 'R1', 'Pehle wala cancel karo'), /cancelled/i);
  assert.match(await send('919300000001', 'R1', 'Chicken Dry price kya hai?'), /₹120/);
  assert.match(await send('919300000001', 'R1', 'Wahi wala'), /kitni plate chahiye/i);
  assert.match(await send('919300000001', 'R1', '2'), /2× Chicken Dry/);
  assert.match(await send('919300000001', 'R1', 'Parcel karna'), /Parcel\/Takeaway/);
  assert.match(await send('919300000001', 'R1', 'Haan'), /Order confirm ho gaya hai/i);
  assert.match(await send('919300000001', 'R1', 'Order status kya hai?'), /CONFIRMED/);

  // C3 (16-22): Interest vs Order ("Chicken tikka achha lagta hai" MUST NOT add to cart!)
  const r16 = await send('919300000002', 'R2', 'Chicken tikka achha lagta hai');
  assert.doesNotMatch(r16, /Added to your order/);
  assert.match(r16, /order karna chahenge/i);
  assert.match(await send('919300000002', 'R2', 'Wahi wala 2 plate'), /2× Chicken Tikka/);
  assert.match(await send('919300000002', 'R2', 'Location bhejo'), /Maninagar East/);
  assert.match(await send('919300000002', 'R2', 'Thoda spicy'), /Noted \(Spicy\)/);
  assert.match(await send('919300000002', 'R2', 'Shivshakti Society, Ahmedabad'), /₹360/);
  assert.match(await send('919300000002', 'R2', 'Haan'), /Order confirm ho gaya hai/i);
  assert.match(await send('919300000002', 'R2', 'Kitna time lagega?'), /35–55 mins/);

  // C4 (23-29): Topic switching + corrections after address already entered
  assert.match(await send('919300000003', 'R3', '1 Butter Chicken'), /1× Butter Chicken/);
  assert.match(await send('919300000003', 'R3', 'Haripura Road, Ahmedabad'), /₹240/);
  assert.match(await send('919300000003', 'R3', 'Nahi, 1 nahi 2 plate'), /2× Butter Chicken/);
  assert.match(await send('919300000003', 'R3', '1 Chicken Biryani'), /1× Chicken Biryani/);
  assert.match(await send('919300000003', 'R3', 'What is the total?'), /₹680/);
  assert.match(await send('919300000003', 'R3', 'remove butter chicken'), /Updated order/);
  assert.match(await send('919300000003', 'R3', 'YES'), /Order Confirmed/);

  // C5 (30-36): Gujarati + Mixed + unexpected topic switch + short replies
  assert.match(await send('919300000004', 'R4', 'આજે શું જમવામાં મળશે?'), /આજે અમારા મેનુમાં/);
  assert.match(await send('919300000004', 'R4', 'દુકાન ક્યાં છે?'), /Maninagar East/);
  assert.match(await send('919300000004', 'R4', 'આજે chicken tikka available છે?'), /હા, Chicken Tikka available છે/);
  assert.match(await send('919300000004', 'R4', '2'), /2× Chicken Tikka/);
  assert.match(await send('919300000004', 'R4', 'Usme ek aur add karo'), /3× Chicken Tikka/);
  assert.match(await send('919300000004', 'R4', 'પાર્સલ'), /પાર્સલ\/ટેકઅવે/);
  assert.match(await send('919300000004', 'R4', 'હા'), /ઓર્ડર કન્ફર્મ થઈ ગયો છે/);

  // C6 (37-43): Roman Gujarati + self-correction + cancel
  assert.match(await send('919300000005', 'R5', 'Aaje shu jamvama malshe?'), /Aaje amara menu ma/);
  assert.match(await send('919300000005', 'R5', 'Chicken Dry ketla rupiya che?'), /₹120/);
  assert.match(await send('919300000005', 'R5', 'Wahi wala 2'), /2× Chicken Dry/);
  assert.match(await send('919300000005', 'R5', 'Nahi, 2 nahi 4 plate'), /4× Chicken Dry/);
  assert.match(await send('919300000005', 'R5', 'Aur dikhao'), /Chicken Tikka/);
  assert.match(await send('919300000005', 'R5', 'Nahi chahiye'), /cancelled/i);
  assert.match(await send('919300000005', 'R5', 'Kem cho'), /Majama/);

  // C7 (44-50): Ambiguous -> clarification + Hindi Devanagari + Human Takeover
  assert.match(await send('919300000006', 'R6', 'Muje dry chahiye'), /Chicken Dry/);
  assert.match(await send('919300000006', 'R6', '2 Chicken Chilli Dry'), /2× Chicken Chilli Dry/);
  assert.match(await send('919300000006', 'R6', 'कम मिर्च'), /2× Chicken Chilli Dry/);
  assert.match(await send('919300000006', 'R6', 'आज खाने में क्या मिलेगा?'), /आज हमारे मेन्यू में/);
  assert.match(await send('919300000006', 'R6', 'Dhiraj Housing Maninagar, Ahmedabad'), /₹320/);
  assert.match(await send('919300000006', 'R6', 'हाँ'), /ऑर्डर कन्फर्म हो गया है/);
  const r50 = await send('919300000006', 'R6', 'Human se baat karni hai');
  assert.equal(r50.escalated, true);

  await db.close();
  fs.rmSync(tmpDir, { recursive: true, force: true });
});
