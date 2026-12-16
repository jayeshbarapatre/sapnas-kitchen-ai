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

test('32 realistic Hindi, Hinglish, and English WhatsApp AI conversation tests + live DB menu updates', async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'sk-conv30-'));
  const dbPath = path.join(tmpDir, 'conv30.db');
  const db = await openDatabase({ dbPath });
  const cfg = makeCfg();
  const engine = createWorkflowEngine(db, cfg);

  const now = Date.now();
  await db.insert('menu_items', {
    name: 'Chicken Tikka',
    description: 'Smoky tandoori boneless',
    category: 'Starters',
    pricePaise: 18000,
    isVeg: 0,
    isAvailable: 1,
    prepTimeMinutes: 20,
    variantsJson: JSON.stringify([{ name: 'Half', pricePaise: 18000 }, { name: 'Full', pricePaise: 32000 }]),
    addonsJson: JSON.stringify([{ name: 'Extra Chutney', pricePaise: 2000 }]),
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
    name: 'Chicken Chilli Dry',
    description: 'Indo-Chinese chilli',
    category: 'Starters',
    pricePaise: 16000,
    isVeg: 0,
    isAvailable: 1,
    prepTimeMinutes: 20,
    updatedAt: now,
  });
  await db.insert('menu_items', {
    name: 'Chicken Biryani',
    description: 'Hyderabadi dum biryani',
    category: 'Biryani',
    pricePaise: 20000,
    isVeg: 0,
    isAvailable: 1,
    prepTimeMinutes: 30,
    updatedAt: now,
  });
  await db.insert('menu_items', {
    name: 'Paneer Tikka',
    description: 'Veg starter',
    category: 'Veg',
    pricePaise: 15000,
    isVeg: 1,
    isAvailable: 1,
    prepTimeMinutes: 20,
    updatedAt: now,
  });
  await db.insert('menu_items', {
    name: 'Expired Special',
    description: 'Temp expired item',
    category: 'Specials',
    pricePaise: 25000,
    isVeg: 0,
    isAvailable: 1,
    availableUntil: now - 60_000,
    prepTimeMinutes: 25,
    updatedAt: now,
  });

  let seq = 1;
  async function send(phone, name, text, wamid = `w_${seq++}`) {
    const res = await engine.processWhatsAppWebhook(waPayload(phone, name, text, wamid));
    return res.results?.[0]?.reply || res.results?.[0];
  }

  // 1. Greeting English
  const r1 = await send('919000000001', 'Aarav', 'Hello');
  assert.match(r1, /Sapna's Kitchen/);
  assert.doesNotMatch(r1, /Expired Special/);

  // 2. Greeting Hindi/Hinglish
  const r2 = await send('919000000002', 'Rohan', 'Namaste');
  assert.match(r2, /Chicken Tikka/);

  // 3. Menu request English
  const r3 = await send('919000000001', 'Aarav', 'menu');
  assert.match(r3, /\*Starters\*/);
  assert.match(r3, /\*Biryani\*/);

  // 4. Menu request Hinglish
  const r4 = await send('919000000002', 'Rohan', 'menu bhejo');
  assert.match(r4, /Chicken Biryani/);

  // 5. Category filter Hinglish: Chicken me kya kya milega?
  const r5 = await send('919000000003', 'Kabir', 'Chicken me kya kya milega?');
  assert.match(r5, /Chicken Tikka/);
  assert.doesNotMatch(r5, /Paneer Tikka/);

  // 6. Category filter Veg
  const r6 = await send('919000000003', 'Kabir', 'Veg me kya hai?');
  assert.match(r6, /Paneer Tikka/);
  assert.doesNotMatch(r6, /Chicken Biryani/);

  // 7. Ambiguous match / clarification: "Muje chicken dry chahiye" -> exact match Chicken Dry OR asks; let's test partial "dry chahiye"
  const r7 = await send('919000000004', 'Neha', 'Muje dry chahiye');
  assert.match(r7, /Chicken Dry/);
  assert.match(r7, /Chicken Chilli Dry/);

  // 8. Exact dish price question
  const r8 = await send('919000000005', 'Priya', 'Chicken Tikka price kya hai?');
  assert.match(r8, /Half ₹180 \/ Full ₹320/);

  // 9. Conversation memory follow-up after price question: "2 plate bhej do"
  const r9 = await send('919000000005', 'Priya', '2 plate bhej do');
  assert.match(r9, /2× Chicken Tikka/);
  assert.match(r9, /₹360/);

  // 10. Spice preference follow-up on active cart
  const r10 = await send('919000000005', 'Priya', 'Thoda spicy rakhna');
  assert.match(r10, /Noted \(Spicy\)/);
  assert.match(r10, /Preferences: Spicy/);

  // 11. Delivery address in session
  const r11 = await send('919000000005', 'Priya', 'B-14 Maninagar East, Ahmedabad');
  assert.match(r11, /Reply YES to confirm/);

  // 12. Confirm order in Hinglish ("Haan")
  const r12 = await send('919000000005', 'Priya', 'Haan');
  assert.match(r12, /Order Confirmed/);
  assert.match(r12, /SK-/);

  // 13. Multi-item Hinglish order: "2 chicken tikka aur 1 chicken biryani"
  const r13 = await send('919000000006', 'Vikram', '2 chicken tikka aur 1 chicken biryani');
  assert.match(r13, /2× Chicken Tikka/);
  assert.match(r13, /1× Chicken Biryani/);
  assert.match(r13, /₹560/);

  // 14. Variant order ("Full Chicken Tikka")
  const r14 = await send('919000000007', 'Sana', '1 Full Chicken Tikka');
  assert.match(r14, /Chicken Tikka \(Full\)/);
  assert.match(r14, /₹320/);

  // 15. Spelling mistake fuzzy matching ("2 chiken tika")
  const r15 = await send('919000000008', 'Raj', '2 chiken tika');
  assert.match(r15, /2× Chicken Tikka/);

  // 16. Spelling mistake fuzzy matching ("1 chiken briyani")
  const r16 = await send('919000000008', 'Raj', '1 chiken briyani');
  assert.match(r16, /1× Chicken Biryani/);

  // 17. Item removal ("remove chicken biryani")
  const r17 = await send('919000000008', 'Raj', 'remove chicken biryani');
  assert.match(r17, /Updated order/);
  assert.doesNotMatch(r17, /Chicken Biryani/);

  // 18. Hinglish number words ("do chicken dry")
  const r18 = await send('919000000009', 'Pooja', 'do chicken dry');
  assert.match(r18, /2× Chicken Dry/);
  assert.match(r18, /₹240/);

  // 19. Less spicy / no onion preference with item
  const r19 = await send('919000000010', 'Karan', '1 chicken dry kam mirchi no onion');
  assert.match(r19, /Less spicy, No onion/);

  // 20. Draft order cancellation ("cancel karna hai")
  const r20 = await send('919000000010', 'Karan', 'Order cancel karna hai');
  assert.match(r20, /cancelled/i);

  // 21. Submitted order cancellation (Priya cancels her CONFIRMED order)
  const r21 = await send('919000000005', 'Priya', 'Order cancel karna hai');
  assert.match(r21, /has been cancelled/i);

  // 22. Order status query after cancel
  const r22 = await send('919000000005', 'Priya', 'What is my order status?');
  assert.match(r22, /CANCELLED/);

  // 23. Order status when no order exists
  const r23 = await send('919000000011', 'Dev', 'Order status kya hai?');
  assert.match(r23, /don't have an active order/i);

  // 24. Delivery time/charges question
  const r24 = await send('919000000011', 'Dev', 'Kitni der lagegi delivery me?');
  assert.match(r24, /Porter/);

  // 25. Live DB price update reflects IMMEDIATELY in next customer conversation
  await db.run('UPDATE menu_items SET "pricePaise" = 15000 WHERE name = ?', ['Chicken Dry']);
  const r25 = await send('919000000012', 'Meera', 'Chicken Dry price kya hai?');
  assert.match(r25, /₹150/);

  // 26. Price question follow-up without dish name ("Price kya hai?" after Chicken Dry)
  const r26 = await send('919000000012', 'Meera', 'Price kya hai?');
  assert.match(r26, /₹150/);

  // 27. Disabled dish is NOT orderable
  await db.run('UPDATE menu_items SET "isAvailable" = 0 WHERE name = ?', ['Paneer Tikka']);
  const r27 = await send('919000000013', 'Zoya', '1 Paneer Tikka');
  assert.doesNotMatch(r27, /Added to your order/);

  // 28. Repeated / duplicate webhook message deduped cleanly
  const dup1 = await engine.processWhatsAppWebhook(waPayload('919000000014', 'Sameer', 'menu', 'dup_wamid_1'));
  const dup2 = await engine.processWhatsAppWebhook(waPayload('919000000014', 'Sameer', 'menu', 'dup_wamid_1'));
  assert.equal(dup1.results[0].duplicate, undefined);
  assert.equal(dup2.results[0].duplicate, true);

  // 29. Human takeover in Hinglish ("Human se baat karni hai")
  const r29 = await send('919000000015', 'Arjun', 'Human se baat karni hai');
  assert.equal(r29.escalated, true);
  assert.equal(r29.reason, 'CUSTOMER_REQUESTED_HUMAN');

  // 30. AI remains PAUSED during human takeover
  const r30 = await send('919000000015', 'Arjun', 'Hello? Koi hai?');
  assert.equal(r30.skipped, true);

  // 31. Two consecutive unrecognized messages trigger AI_UNCERTAIN -> NEEDS_HUMAN
  const r31a = await send('919000000016', 'Tina', 'asdfghjkl xyz123');
  assert.match(r31a, /clarify/i);
  const r31b = await send('919000000016', 'Tina', 'qwertyuiop 98765');
  assert.equal(r31b.escalated, true);

  // 32. Unknown customer generic Hinglish menu query ("kya milta hai")
  const r32 = await send('919000000017', 'Ankit', 'Yahan kya milta hai?');
  assert.match(r32, /Chicken Tikka/);

  await db.close();
  fs.rmSync(tmpDir, { recursive: true, force: true });
});
