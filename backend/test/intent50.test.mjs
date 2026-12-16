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

test('50+ realistic multi-message intent understanding tests (context, short replies, parcel, location, corrections)', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-intent50-'));
  const db = await openDatabase({ dbPath: path.join(tmpDir, 'intent50.db') });
  const engine = createWorkflowEngine(db, makeCfg());

  const now = Date.now();
  await db.insert('menu_items', { name: 'Chicken Tikka', description: 'Smoky tandoori', category: 'Chicken', pricePaise: 18000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 20, updatedAt: now });
  await db.insert('menu_items', { name: 'Chicken Dry', description: 'Spicy dry fry', category: 'Chicken', pricePaise: 12000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 20, updatedAt: now });
  await db.insert('menu_items', { name: 'Chicken Chilli Dry', description: 'Chilli fry', category: 'Chicken', pricePaise: 16000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 20, updatedAt: now });
  await db.insert('menu_items', { name: 'Chicken Biryani', description: 'Hyderabadi dum', category: 'Biryani', pricePaise: 20000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 30, updatedAt: now });
  await db.insert('menu_items', { name: 'Butter Chicken', description: 'Rich gravy', category: 'Curries', pricePaise: 24000, isVeg: 0, isAvailable: 1, prepTimeMinutes: 25, updatedAt: now });

  let seq = 1;
  async function send(phone, name, text) {
    const res = await engine.processWhatsAppWebhook(waPayload(phone, name, text, `i_${seq++}`));
    return res.results?.[0]?.reply || res.results?.[0];
  }

  // Conversation 1 (1-7): Exact context flow: Hi -> Chicken mein kya milega? -> Tikka -> 2 -> Nahi bas -> Address -> Haan
  assert.equal(await send('919200000001', 'U1', 'Hi'), 'Hi');
  assert.match(await send('919200000001', 'U1', 'Chicken mein kya milega?'), /Chicken Tikka/);
  assert.match(await send('919200000001', 'U1', 'Tikka'), /kitni plate chahiye/i);
  assert.match(await send('919200000001', 'U1', '2'), /2× Chicken Tikka/);
  assert.match(await send('919200000001', 'U1', 'Nahi bas'), /delivery address/i);
  assert.match(await send('919200000001', 'U1', 'B-14 Maninagar East, Ahmedabad'), /₹360/);
  assert.match(await send('919200000001', 'U1', 'Haan'), /Order confirm ho gaya hai/i);

  // Conversation 2 (8-14): Parcel / Takeaway flow without needing delivery address
  assert.equal(await send('919200000002', 'U2', 'Hello'), 'Hello');
  assert.match(await send('919200000002', 'U2', '1 Butter Chicken'), /1× Butter Chicken/);
  assert.match(await send('919200000002', 'U2', 'Thoda spicy'), /Noted \(Spicy\)/);
  assert.match(await send('919200000002', 'U2', 'Parcel karna'), /Parcel\/Takeaway/);
  assert.match(await send('919200000002', 'U2', 'Haan'), /Order confirm ho gaya hai/i);
  assert.match(await send('919200000002', 'U2', 'Location bhejo'), /Maninagar East, Ahmedabad/);
  assert.match(await send('919200000002', 'U2', 'Kitna time lagega?'), /35–55 mins/);

  // Conversation 3 (15-21): "Kitne ka?" -> "2 plate" -> "Aur dikhao" -> add item -> remove item -> confirm
  assert.match(await send('919200000003', 'U3', 'Chicken Dry hai?'), /Chicken Dry available hai/);
  assert.match(await send('919200000003', 'U3', 'Kitne ka?'), /₹120/);
  assert.match(await send('919200000003', 'U3', '2 plate'), /2× Chicken Dry/);
  assert.match(await send('919200000003', 'U3', 'Aur dikhao'), /Chicken Biryani/);
  assert.match(await send('919200000003', 'U3', '1 Chicken Biryani'), /1× Chicken Biryani/);
  assert.match(await send('919200000003', 'U3', 'remove chicken dry'), /Updated order/);
  assert.match(await send('919200000003', 'U3', 'Nahi chahiye'), /cancelled/i);

  // Conversation 4 (22-27): Never confirm order from "Haan" when no pending confirmation exists!
  const r22 = await send('919200000004', 'U4', 'Haan');
  assert.doesNotMatch(r22, /Order confirm/i);
  assert.match(await send('919200000004', 'U4', 'Kya order kar sakte hain?'), /Kya aap menu dekhna chahenge/);
  assert.match(await send('919200000004', 'U4', 'Haan'), /Chicken Tikka/);
  assert.match(await send('919200000004', 'U4', '2 chiken briyani'), /2× Chicken Biryani/);
  assert.match(await send('919200000004', 'U4', 'A-32 Haripura Ahmedabad'), /₹400/);
  assert.match(await send('919200000004', 'U4', 'Haan'), /Order confirm ho gaya hai/i);

  // Conversation 5 (28-33): Gujarati script flow with short "2" & location & cancel
  assert.match(await send('919200000005', 'U5', 'આજે શું જમવામાં મળશે?'), /આજે અમારા મેનુમાં/);
  assert.match(await send('919200000005', 'U5', 'આજે chicken tikka available છે?'), /હા, Chicken Tikka available છે/);
  assert.match(await send('919200000005', 'U5', '2'), /2× Chicken Tikka/);
  assert.match(await send('919200000005', 'U5', 'પાર્સલ'), /પાર્સલ\/ટેકઅવે/);
  assert.match(await send('919200000005', 'U5', 'હા'), /ઓર્ડર કન્ફર્મ થઈ ગયો છે/);
  assert.match(await send('919200000005', 'U5', 'દુકાન ક્યાં છે?'), /Maninagar East/);

  // Conversation 6 (34-39): Roman Gujarati + topic switch + language switch
  assert.match(await send('919200000006', 'U6', 'Aaje shu jamvama malshe?'), /Aaje amara menu ma/);
  assert.match(await send('919200000006', 'U6', 'Chicken Dry ketla rupiya che?'), /₹120/);
  assert.match(await send('919200000006', 'U6', '3'), /3× Chicken Dry/);
  assert.match(await send('919200000006', 'U6', 'Actually parcel please'), /Parcel/);
  assert.match(await send('919200000006', 'U6', 'What is the total?'), /₹360/);
  assert.match(await send('919200000006', 'U6', 'YES'), /Order Confirmed/);

  // Conversation 7 (40-44): Hindi Devanagari + spelling mistakes + cancel submitted
  assert.match(await send('919200000007', 'U7', 'आज खाने में क्या मिलेगा?'), /आज हमारे मेन्यू में/);
  assert.match(await send('919200000007', 'U7', '2 buter chiken'), /2× Butter Chicken/);
  assert.match(await send('919200000007', 'U7', 'Kankaria Road Ahmedabad'), /₹480/);
  assert.match(await send('919200000007', 'U7', 'हाँ'), /ऑर्डर कन्फर्म हो गया है/);
  assert.match(await send('919200000007', 'U7', 'Order cancel karna hai'), /has been cancelled/i);

  // Conversation 8 (45-50): Ambiguous query -> clarification -> resolved + delivery + human takeover
  assert.match(await send('919200000008', 'U8', 'Muje dry chahiye'), /Chicken Dry/);
  assert.match(await send('919200000008', 'U8', '1 Chicken Chilli Dry'), /1× Chicken Chilli Dry/);
  assert.match(await send('919200000008', 'U8', 'less spicy'), /Less spicy/);
  assert.match(await send('919200000008', 'U8', 'Near Dhiraj Housing Ahmedabad'), /₹160/);
  assert.match(await send('919200000008', 'U8', 'Kitni der lagegi?'), /35–55 mins/);
  const r50 = await send('919200000008', 'U8', 'Human se baat karni hai');
  assert.equal(r50.escalated, true);

  // Conversation 9 (51-52): Real customer phrasing caught in live logs ("I want chicken dry 2 plates", "Make it 2 chicken dry")
  assert.match(await send('919200000009', 'U9', 'I want chicken dry 2 plates'), /2× Chicken Dry/);
  assert.match(await send('919200000009', 'U9', 'Make it 3 chicken dry'), /3× Chicken Dry/);

  await db.close();
  fs.rmSync(tmpDir, { recursive: true, force: true });
});
