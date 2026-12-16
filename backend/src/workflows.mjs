import { normalizeIndianPhone } from './config.mjs';
import { analyzeCustomerMessage, geocodeAddress, isMenuItemOrderable, parseJsonSafe, requestPorterBooking, sendFcmPush, sendWhatsAppText } from './integrations.mjs';

const HUMAN_CONTROLLED_STATES = new Set([
  'NEEDS_HUMAN',
  'HUMAN_ASSIGNED',
  'HUMAN_HANDLING',
  'WAITING_FOR_CUSTOMER',
  'SYSTEM_ERROR',
]);

function formatRupees(paise) {
  return `₹${Math.round(Number(paise || 0) / 100)}`;
}

function whenLang(lang, map) {
  return map[lang] || map.en;
}

function startOfTodayMs(now = Date.now()) {
  const d = new Date(now);
  d.setHours(0, 0, 0, 0);
  return d.getTime();
}

export function createWorkflowEngine(db, cfg) {
  async function emitNotification({
    eventKey,
    category,
    eventType,
    priority,
    title,
    body,
    order = null,
    conversationId = null,
    customerPhone = null,
    statusLabel = null,
    amountPaise = null,
    takeoverReason = null,
    lastCustomerMessage = null,
    lastCompletedStep = null,
    requiredAction = null,
  }) {
    const now = Date.now();
    const res = await db.insert(
      'owner_notifications',
      {
        eventKey,
        category,
        eventType,
        priority,
        title,
        body,
        orderId: order?.id ?? null,
        orderNumber: order?.orderNumber ?? null,
        conversationId: conversationId ?? order?.conversationId ?? null,
        customerPhone: customerPhone ?? order?.customerPhone ?? null,
        statusLabel: statusLabel ?? order?.status ?? null,
        amountPaise: amountPaise ?? order?.totalPaise ?? null,
        takeoverReason,
        lastCustomerMessage,
        lastCompletedStep,
        requiredAction,
        isRead: 0,
        deliveryStatus: 'BACKEND_STORED',
        createdAt: now,
        updatedAt: now,
      },
      { ignoreConflict: true, hasId: true },
    );
    if (!res.inserted || !res.id) return null;
    const id = res.id;
    const notif = await db.get('SELECT * FROM owner_notifications WHERE id = ?', [id]);

    // Attempt FCM HTTP v1 push if device tokens exist
    const tokens = await db.all('SELECT token FROM device_tokens');
    if (tokens.length > 0 && notif) {
      const pushRes = await sendFcmPush(cfg, tokens[0].token, notif);
      await db.run(
        'UPDATE owner_notifications SET "deliveryStatus" = ?, "deliveryError" = ?, "updatedAt" = ? WHERE id = ?',
        [pushRes.status, pushRes.error, Date.now(), id],
      );
    }
    return id;
  }

  async function triggerTakeover({
    conversationId,
    reason,
    reasonDetail,
    lastCustomerMessage = '',
    lastCompletedStep = 'Message received',
    requiredAction = 'Review customer chat and respond manually',
    order = null,
    incidentKey,
    isSystemError = false,
  }) {
    const now = Date.now();
    const conv = await db.get('SELECT * FROM conversations WHERE id = ?', [conversationId]);
    if (!conv) return null;
    const targetState = isSystemError ? 'SYSTEM_ERROR' : 'NEEDS_HUMAN';

    await db.run(
      `UPDATE conversations
       SET "workflowState" = ?, "manualTakeover" = 1, "takeoverReason" = ?, "lastCompletedStep" = ?, "activeIncidentKey" = ?, "linkedOrderId" = COALESCE(?, "linkedOrderId")
       WHERE id = ?`,
      [targetState, `${reason}: ${reasonDetail}`, lastCompletedStep, incidentKey, order?.id ?? null, conversationId],
    );

    const existing = await db.get('SELECT * FROM takeover_incidents WHERE "incidentKey" = ?', [incidentKey]);
    if (existing && existing.state !== 'RESOLVED') {
      await db.run('UPDATE takeover_incidents SET "escalatedCount" = "escalatedCount" + 1, "updatedAt" = ? WHERE id = ?', [
        now,
        existing.id,
      ]);
      return existing.id;
    }

    const ins = await db.insert(
      'takeover_incidents',
      {
        incidentKey,
        conversationId,
        customerPhone: conv.customerPhone,
        customerName: conv.customerName || conv.customerPhone,
        orderId: order?.id ?? conv.linkedOrderId ?? null,
        orderNumber: order?.orderNumber ?? null,
        state: targetState,
        reason,
        reasonDetail,
        lastCustomerMessage,
        lastCompletedStep,
        requiredAction,
        createdAt: now,
        updatedAt: now,
      },
      { ignoreConflict: true, hasId: true },
    );
    if (!ins.inserted || !ins.id) return null;
    const incId = ins.id;

    await emitNotification({
      eventKey: `takeover:${incidentKey}`,
      category: 'TAKEOVER',
      eventType: 'AI_TAKEOVER_ALERT',
      priority: 'CRITICAL',
      title: `AI Takeover Required · ${conv.customerName || conv.customerPhone}`,
      body: `Reason: ${reason} (${reasonDetail}) | Last msg: "${lastCustomerMessage.slice(0, 80)}" | Action: ${requiredAction}`,
      order,
      conversationId,
      customerPhone: conv.customerPhone,
      statusLabel: targetState,
      takeoverReason: `${reason}: ${reasonDetail}`,
      lastCustomerMessage,
      lastCompletedStep,
      requiredAction,
    });
    return incId;
  }

  async function findOrCreateConversation(phoneE164, name) {
    const existing = await db.get('SELECT * FROM conversations WHERE "customerPhone" = ?', [phoneE164]);
    if (existing) return existing;
    const now = Date.now();
    const ins = await db.insert(
      'conversations',
      {
        customerPhone: phoneE164,
        customerName: name || phoneE164,
        lastMessageAt: now,
        createdAt: now,
      },
      { ignoreConflict: true, hasId: true },
    );
    if (ins.id) return db.get('SELECT * FROM conversations WHERE id = ?', [ins.id]);
    return db.get('SELECT * FROM conversations WHERE "customerPhone" = ?', [phoneE164]);
  }

  async function appendMessage(conversationId, direction, author, body, externalKey = null, deliveryStatus = 'STORED') {
    const now = Date.now();
    const res = await db.insert(
      'messages',
      {
        conversationId,
        direction,
        author,
        body: body.trim(),
        externalKey,
        deliveryStatus,
        createdAt: now,
      },
      { ignoreConflict: true, hasId: true },
    );
    if (!res.inserted) return null;
    await db.run('UPDATE conversations SET "lastMessagePreview" = ?, "lastMessageAt" = ? WHERE id = ?', [
      `${author === 'CUSTOMER' ? '' : `${author}: `}${body.trim().slice(0, 80)}`,
      now,
      conversationId,
    ]);
    return res.id;
  }

  async function nextOrderNumber(now = Date.now()) {
    const d = new Date(now);
    const yy = String(d.getFullYear()).slice(-2);
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const dd = String(d.getDate()).padStart(2, '0');
    const prefix = `SK-${yy}${mm}${dd}-`;
    const row = await db.get('SELECT COUNT(*) AS cnt FROM orders WHERE "orderNumber" LIKE ?', [`${prefix}%`]);
    return `${prefix}${String(Number(row?.cnt || 0) + 1).padStart(3, '0')}`;
  }

  async function createOrderFromSession(conv, session) {
    const now = Date.now();
    const reqKey = `wa-${conv.id}-turn-${session.turns || now}`;
    const dup = await db.get('SELECT * FROM orders WHERE "requestKey" = ?', [reqKey]);
    if (dup) return dup;

    const orderNumber = await nextOrderNumber(now);
    const subtotalPaise = session.items.reduce((sum, l) => sum + l.pricePaise * l.quantity, 0);
    const ins = await db.insert(
      'orders',
      {
        orderNumber,
        conversationId: conv.id,
        customerPhone: conv.customerPhone,
        customerName: session.customerName || conv.customerName || conv.customerPhone,
        deliveryAddress: session.address,
        itemsJson: JSON.stringify(session.items),
        subtotalPaise,
        deliveryFeePaise: 0,
        totalPaise: subtotalPaise,
        notes: session.notes ? `WhatsApp Cloud AI order · ${session.notes}` : 'WhatsApp Cloud AI order',
        status: 'CONFIRMED',
        requestKey: reqKey,
        customerConfirmedAt: now,
        confirmedAt: now,
        createdAt: now,
        updatedAt: now,
      },
      { hasId: true },
    );
    const order = await db.get('SELECT * FROM orders WHERE id = ?', [ins.id]);
    await db.run('UPDATE conversations SET "linkedOrderId" = ?, "lastCompletedStep" = ? WHERE id = ?', [
      order.id,
      `Order ${orderNumber} created`,
      conv.id,
    ]);

    await emitNotification({
      eventKey: `order:new:${order.id}`,
      category: 'ORDER',
      eventType: 'NEW_ORDER_RECEIVED',
      priority: 'HIGH',
      title: `New Order Received · ${order.orderNumber}`,
      body: `${order.customerPhone} · ${formatRupees(order.totalPaise)} · ${session.items.map((i) => `${i.name}×${i.quantity}`).join(', ')}`,
      order,
      amountPaise: order.totalPaise,
    });

    // Dispatch chef WhatsApp ticket automatically
    const chefMsg = [
      `🍳 NEW ORDER — ${order.orderNumber}`,
      `Customer: ${order.customerName} (${order.customerPhone})`,
      `Items: ${session.items.map((i) => `${i.name}${i.variant ? ` (${i.variant})` : ''} × ${i.quantity}`).join(', ')}`,
      ...(session.notes ? [`Note: ${session.notes}`] : []),
      `Total: ${formatRupees(order.totalPaise)}`,
      `Address: ${order.deliveryAddress}`,
      `Reply: ACCEPT ${order.orderNumber}, PREPARING ${order.orderNumber}, or READY ${order.orderNumber}`,
    ].join('\n');
    const chefSend = await sendWhatsAppText(cfg, cfg.chefWhatsAppNumber, chefMsg);
    if (!chefSend.ok) {
      await emitNotification({
        eventKey: `chef-dispatch-fail:${order.id}`,
        category: 'SYSTEM',
        eventType: 'OPERATIONAL_ERROR',
        priority: 'CRITICAL',
        title: `Chef WhatsApp Alert Failed · ${order.orderNumber}`,
        body: chefSend.error || 'Could not reach Chef WhatsApp',
        order,
      });
    }
    return order;
  }

  async function handleChefMessage(bodyText) {
    const match = bodyText.trim().match(/^(ACCEPT|PREPARING|READY|REJECT)(?:\s+#?([A-Za-z0-9-]+))?$/i);
    if (!match) {
      return { handled: false, summary: `Unrecognized chef command: ${bodyText}` };
    }
    const cmd = match[1].toUpperCase();
    const orderRef = match[2] ? match[2].toUpperCase() : null;
    const order = orderRef
      ? await db.get('SELECT * FROM orders WHERE UPPER(REPLACE("orderNumber", \'-\', \'\')) = UPPER(REPLACE(?, \'-\', \'\'))', [orderRef])
      : await db.get(
          `SELECT * FROM orders WHERE status IN ('CONFIRMED','SENT_TO_KITCHEN','PREPARING') ORDER BY "createdAt" DESC LIMIT 1`,
        );

    if (!order) return { handled: false, summary: `No active order matches ${orderRef || 'latest'}` };
    const now = Date.now();

    if (cmd === 'ACCEPT') {
      await db.run('UPDATE orders SET status = ?, "updatedAt" = ? WHERE id = ?', ['SENT_TO_KITCHEN', now, order.id]);
      const updated = await db.get('SELECT * FROM orders WHERE id = ?', [order.id]);
      await emitNotification({
        eventKey: `chef:accept:${order.id}:${now}`,
        category: 'ORDER',
        eventType: 'ORDER_ACCEPTED_BY_CHEF',
        priority: 'NORMAL',
        title: `Order Accepted by Chef · ${order.orderNumber}`,
        body: `${order.customerPhone} · ${formatRupees(order.totalPaise)}`,
        order: updated,
      });
      return { handled: true, orderNumber: order.orderNumber, status: 'SENT_TO_KITCHEN' };
    }

    if (cmd === 'PREPARING') {
      await db.run('UPDATE orders SET status = ?, "updatedAt" = ? WHERE id = ?', ['PREPARING', now, order.id]);
      const updated = await db.get('SELECT * FROM orders WHERE id = ?', [order.id]);
      await emitNotification({
        eventKey: `chef:prep:${order.id}:${now}`,
        category: 'ORDER',
        eventType: 'ORDER_PREPARATION_STARTED',
        priority: 'NORMAL',
        title: `Order Preparation Started · ${order.orderNumber}`,
        body: `${order.customerPhone} · Kitchen preparing order`,
        order: updated,
      });
      return { handled: true, orderNumber: order.orderNumber, status: 'PREPARING' };
    }

    if (cmd === 'REJECT') {
      await db.run('UPDATE orders SET status = ?, "updatedAt" = ? WHERE id = ?', ['CANCELLED', now, order.id]);
      const updated = await db.get('SELECT * FROM orders WHERE id = ?', [order.id]);
      await emitNotification({
        eventKey: `chef:reject:${order.id}`,
        category: 'ORDER',
        eventType: 'ORDER_REJECTED',
        priority: 'HIGH',
        title: `Order Rejected by Chef · ${order.orderNumber}`,
        body: `${order.customerPhone} · Needs customer follow-up`,
        order: updated,
      });
      return { handled: true, orderNumber: order.orderNumber, status: 'CANCELLED' };
    }

    // READY -> mark ready -> trigger Porter delivery -> send QR request
    await db.run('UPDATE orders SET status = ?, "readyAt" = ?, "updatedAt" = ? WHERE id = ?', ['READY', now, now, order.id]);
    const readyOrder = await db.get('SELECT * FROM orders WHERE id = ?', [order.id]);
    await emitNotification({
      eventKey: `chef:ready:${order.id}`,
      category: 'ORDER',
      eventType: 'ORDER_READY',
      priority: 'HIGH',
      title: `Order Ready · ${order.orderNumber}`,
      body: `${order.customerPhone} · Dispatching delivery agent / Porter`,
      order: readyOrder,
    });

    await emitNotification({
      eventKey: `porter:req:${order.id}`,
      category: 'ORDER',
      eventType: 'PORTER_BOOKING_REQUESTED',
      priority: 'NORMAL',
      title: `Porter Booking Requested · ${order.orderNumber}`,
      body: `Pickup: ${cfg.pickupAddress} -> Drop: ${order.deliveryAddress}`,
      order: readyOrder,
    });

    const [pickupCoords, dropCoords] = await Promise.all([
      geocodeAddress(cfg, cfg.pickupAddress),
      geocodeAddress(cfg, readyOrder.deliveryAddress),
    ]);
    const porter = await requestPorterBooking(cfg, readyOrder, { pickup: pickupCoords, drop: dropCoords });
    if (porter.ok) {
      await db.run(
        'UPDATE orders SET status = ?, "porterReference" = ?, "porterTrackingUrl" = ?, "deliveryStatus" = ?, "updatedAt" = ? WHERE id = ?',
        ['BOOKED', porter.reference, porter.trackingUrl, 'BOOKED', Date.now(), order.id],
      );
      const bookedOrder = await db.get('SELECT * FROM orders WHERE id = ?', [order.id]);
      await emitNotification({
        eventKey: `porter:ok:${order.id}:${porter.reference}`,
        category: 'ORDER',
        eventType: 'PORTER_BOOKING_CONFIRMED',
        priority: 'NORMAL',
        title: `Porter Booking Confirmed · ${order.orderNumber}`,
        body: `Ref ${porter.reference}${porter.dryRun ? ' [DRY_RUN SANDBOX]' : ''}`,
        order: bookedOrder,
      });

      const qrPayload = cfg.merchantUpiId
        ? `upi://pay?pa=${encodeURIComponent(cfg.merchantUpiId)}&pn=${encodeURIComponent(cfg.businessName)}&am=${(order.totalPaise / 100).toFixed(2)}&cu=INR&tn=${encodeURIComponent(`Order ${order.orderNumber}`)}`
        : `ORDER:${order.orderNumber}|AMOUNT:${formatRupees(order.totalPaise)}`;
      const qrKey = `qr:${order.id}:${order.totalPaise}`;
      await db.insert(
        'payment_records',
        {
          orderId: order.id,
          orderNumber: order.orderNumber,
          customerPhone: order.customerPhone,
          amountPaise: order.totalPaise,
          method: 'UPI_QR',
          status: 'QR_SENT',
          qrPayload,
          dedupeKey: qrKey,
          createdAt: Date.now(),
          updatedAt: Date.now(),
        },
        { ignoreConflict: true, hasId: true },
      );
      await db.run('UPDATE orders SET "paymentStatus" = ? WHERE id = ? AND "paymentStatus" = ?', ['QR_SENT', order.id, 'UNPAID']);

      await sendWhatsAppText(
        cfg,
        order.customerPhone,
        `Your order ${order.orderNumber} is ready & rider booked (${porter.reference}).\nTrack: ${porter.trackingUrl || 'Pending'}\nPay ${formatRupees(order.totalPaise)} via UPI: ${qrPayload}`,
      );
      await emitNotification({
        eventKey: `payqr:${order.id}`,
        category: 'PAYMENT',
        eventType: 'PAYMENT_QR_SENT',
        priority: 'NORMAL',
        title: `Payment QR Sent · ${order.orderNumber}`,
        body: `Sent payment request for ${formatRupees(order.totalPaise)} to ${order.customerPhone}`,
        order: bookedOrder,
      });
      return { handled: true, orderNumber: order.orderNumber, status: 'BOOKED', porterReference: porter.reference, dryRun: porter.dryRun };
    }

    await db.run('UPDATE orders SET status = ?, "deliveryStatus" = ?, "updatedAt" = ? WHERE id = ?', [
      'BOOKING_FAILED',
      'FAILED',
      Date.now(),
      order.id,
    ]);
    const failedOrder = await db.get('SELECT * FROM orders WHERE id = ?', [order.id]);
    await emitNotification({
      eventKey: `porter:fail:${order.id}`,
      category: 'ORDER',
      eventType: 'PORTER_BOOKING_FAILED',
      priority: 'CRITICAL',
      title: `Porter Booking Failed · ${order.orderNumber}`,
      body: porter.error || 'Porter booking failed',
      order: failedOrder,
    });
    if (order.conversationId) {
      await triggerTakeover({
        conversationId: order.conversationId,
        reason: 'PORTER_BOOKING_FAILED',
        reasonDetail: porter.error || 'Porter booking failed',
        lastCustomerMessage: '',
        lastCompletedStep: `Order ${order.orderNumber} marked READY`,
        requiredAction: `Book Porter manually for ${order.orderNumber}`,
        order: failedOrder,
        incidentKey: `porter-fail:${order.id}`,
      });
    }
    return { handled: true, orderNumber: order.orderNumber, status: 'BOOKING_FAILED', error: porter.error };
  }

  async function processCustomerMessage(conv, bodyText, wamid) {
    if (conv.manualTakeover || HUMAN_CONTROLLED_STATES.has(conv.workflowState)) {
      return { skipped: true, reason: `AI paused under state ${conv.workflowState}` };
    }
    const aiSetting = await db.get('SELECT value FROM kv_settings WHERE key = ?', ['aiStatus']);
    if (aiSetting?.value !== 'ACTIVE') {
      return { skipped: true, reason: 'Global AI paused' };
    }

    const menuItems = (await db.all('SELECT * FROM menu_items')).map((m) => ({
      ...m,
      isVeg: Boolean(m.isVeg),
      isAvailable: Boolean(m.isAvailable),
    }));
    let session = conv.agentSessionJson
      ? JSON.parse(conv.agentSessionJson)
      : { stage: 'IDLE', items: [], customerName: null, address: null, turns: 0 };
    session.turns = Number(session.turns || 0) + 1;
    const recentMessages = (
      await db.all('SELECT direction, body FROM messages WHERE "conversationId" = ? ORDER BY "createdAt" DESC LIMIT 8', [conv.id])
    ).reverse();

    const u = await analyzeCustomerMessage(cfg, bodyText, menuItems, session, recentMessages);
    session.language = u.lang || session.language || 'en';
    if (u.intent === 'AI_ERROR') {
      await triggerTakeover({
        conversationId: conv.id,
        reason: 'AI_SERVICE_FAILURE',
        reasonDetail: u.error || 'AI service error',
        lastCustomerMessage: bodyText,
        lastCompletedStep: conv.lastCompletedStep || 'Conversation started',
        requiredAction: 'Check AI key or reply manually on WhatsApp',
        incidentKey: `ai-err:${conv.id}:${wamid}`,
        isSystemError: true,
      });
      return { escalated: true, reason: 'AI_SERVICE_FAILURE' };
    }

    if (u.needsHuman || u.intent === 'HUMAN_REQUEST') {
      await triggerTakeover({
        conversationId: conv.id,
        reason: 'CUSTOMER_REQUESTED_HUMAN',
        reasonDetail: 'Customer asked to speak with owner/human',
        lastCustomerMessage: bodyText,
        lastCompletedStep: `Stage ${session.stage}`,
        requiredAction: `Reply to ${conv.customerPhone} manually`,
        incidentKey: `human:${conv.id}`,
      });
      const reply = "I've alerted our kitchen team right away — someone will message you shortly.";
      const sent = await sendWhatsAppText(cfg, conv.customerPhone, reply);
      await appendMessage(conv.id, 'OUTGOING', 'AI', reply, null, sent.status);
      return { escalated: true, reason: 'CUSTOMER_REQUESTED_HUMAN' };
    }

    if (u.confidence < cfg.aiConfidenceThreshold) {
      const nextCount = Number(conv.failedUnderstandCount || 0) + 1;
      await db.run('UPDATE conversations SET "failedUnderstandCount" = ?, "workflowState" = ? WHERE id = ?', [
        nextCount,
        'AI_UNCERTAIN',
        conv.id,
      ]);
      if (nextCount >= 2) {
        await triggerTakeover({
          conversationId: conv.id,
          reason: 'AI_UNDERSTANDING_FAILED_TWICE',
          reasonDetail: `Low confidence (${u.confidence.toFixed(2)}) twice`,
          lastCustomerMessage: bodyText,
          lastCompletedStep: `Attempted parsing twice at stage ${session.stage}`,
          requiredAction: 'Take over chat and help customer',
          incidentKey: `uncertain2:${conv.id}`,
        });
        return { escalated: true, reason: 'AI_UNDERSTANDING_FAILED_TWICE' };
      }
      const clarify =
        menuItems.length === 0
          ? `Welcome to ${cfg.businessName}! Let me connect you with our team or share the dish name you'd like.`
          : `Could you clarify which dish from our menu you'd like (${menuItems.filter((m) => m.isAvailable).map((m) => `${m.name} ₹${m.pricePaise / 100}`).join(', ')})? Or reply 'human' anytime.`;
      const sent = await sendWhatsAppText(cfg, conv.customerPhone, clarify);
      await appendMessage(conv.id, 'OUTGOING', 'AI', clarify, null, sent.status);
      return { reply: clarify, workflowState: 'AI_UNCERTAIN' };
    }

    await db.run('UPDATE conversations SET "failedUnderstandCount" = 0 WHERE id = ?', [conv.id]);

    let replyText = '';
    const available = menuItems.filter((m) => isMenuItemOrderable(m));
    const formatItemLine = (m) => {
      const variants = parseJsonSafe(m.variantsJson, []);
      const priceStr = variants.length > 0
        ? variants.map((v) => `${v.name} ${formatRupees(v.pricePaise)}`).join(' / ')
        : formatRupees(m.pricePaise);
      return `• ${m.name} — ${priceStr}${m.description ? ` (${m.description})` : ''}`;
    };
    const buildSummary = (s) => {
      const total = s.items.reduce((sum, x) => sum + Number(x.pricePaise) * Number(x.quantity), 0);
      const itemLines = s.items.map((x) => `• ${x.quantity}× ${x.name}${x.variant ? ` (${x.variant})` : ''} — ${formatRupees(Number(x.pricePaise) * Number(x.quantity))}`).join('\n');
      const noteLine = s.notes ? `\nPreferences: ${s.notes}` : '';
      return { total, text: `${itemLines}${noteLine}\nTotal: ${formatRupees(total)}` };
    };

    const lang = session.language || 'en';
    const priceLabel = (m) => {
      const variants = parseJsonSafe(m.variantsJson, []);
      return variants.length > 0
        ? variants.map((v) => `${v.name} ${formatRupees(v.pricePaise)}`).join(' / ')
        : formatRupees(m.pricePaise);
    };

    if (u.intent === 'GREETING') {
      replyText = u.exactReply || (lang === 'gu' ? 'નમસ્તે' : lang === 'hi' ? 'नमस्ते' : 'Hello');
    } else if (u.intent === 'CAN_ORDER_QUESTION') {
      session.stage = 'OFFERED_MENU';
      replyText = whenLang(lang, {
        gu: 'તમે અમારા મેનુમાંથી ઉપલબ્ધ વાનગીઓ ઓર્ડર કરી શકો છો. શું તમે મેનુ જોવા માંગો છો?',
        gu_roman: 'Tame amara menu mathi available dishes order kari shako cho. Shu tame menu jova mango cho?',
        hi: 'आप हमारे मेन्यू से उपलब्ध व्यंजन ऑर्डर कर सकते हैं। क्या आप मेन्यू देखना चाहेंगे?',
        hinglish: 'Aap hamare menu se available dishes order kar sakte hain. Kya aap menu dekhna chahenge?',
        en: 'You can order any available dishes from our menu. Would you like to see the menu?',
      });
    } else if (u.intent === 'DISH_AVAILABILITY_QUESTION' && u.items.length > 0) {
      const target = available.find((m) => Number(m.id) === Number(u.items[0].menuItemId)) || u.items[0];
      session.lastDishId = target.id || target.menuItemId;
      session.pendingDishId = session.lastDishId;
      session.lastDishName = target.name;
      session.stage = 'COLLECTING_QUANTITY';
      const p = priceLabel(target);
      replyText = whenLang(lang, {
        gu: `હા, ${target.name} available છે (${p}). કેટલી quantity જોઈએ?`,
        gu_roman: `Ha, ${target.name} available che (${p}). Ketli quantity joiye?`,
        hi: `हाँ, ${target.name} उपलब्ध है (${p})। कितनी प्लेट चाहिए?`,
        hinglish: `Haan, ${target.name} available hai (${p}). Kitni plate chahiye?`,
        en: `Yes, ${target.name} is available (${p}). How many would you like?`,
      });
    } else if (u.intent === 'DISH_SELECTION_NO_QTY' && u.items.length > 0) {
      const target = available.find((m) => Number(m.id) === Number(u.items[0].menuItemId)) || u.items[0];
      session.lastDishId = target.id || target.menuItemId;
      session.pendingDishId = session.lastDishId;
      session.lastDishName = target.name;
      session.stage = 'COLLECTING_QUANTITY';
      replyText = whenLang(lang, {
        gu: `${target.name} (${priceLabel(target)}) ની કેટલી પ્લેટ જોઈએ?`,
        gu_roman: `${target.name} (${priceLabel(target)}) ni ketli plate joiye?`,
        hi: `${target.name} (${priceLabel(target)}) की कितनी प्लेट चाहिए?`,
        hinglish: `${target.name} (${priceLabel(target)}) ki kitni plate chahiye?`,
        en: `How many plates of ${target.name} (${priceLabel(target)}) would you like?`,
      });
    } else if (u.intent === 'DISH_INTEREST' && u.items.length > 0) {
      const target = available.find((m) => Number(m.id) === Number(u.items[0].menuItemId)) || u.items[0];
      session.lastDishId = target.id || target.menuItemId;
      session.pendingDishId = session.lastDishId;
      session.lastDishName = target.name;
      session.stage = 'COLLECTING_QUANTITY';
      replyText = whenLang(lang, {
        gu: `${target.name} (${priceLabel(target)}) તાજું ઉપલબ્ધ છે. શું તમે ઓર્ડર કરવા માંગો છો?`,
        gu_roman: `${target.name} (${priceLabel(target)}) fresh available che. Shu tame order karva mango cho?`,
        hi: `${target.name} (${priceLabel(target)}) ताज़ा उपलब्ध है। क्या आप ऑर्डर करना चाहेंगे?`,
        hinglish: `${target.name} (${priceLabel(target)}) fresh available hai. Kya aap order karna chahenge?`,
        en: `${target.name} (${priceLabel(target)}) is freshly available. Would you like to order it?`,
      });
    } else if (u.intent === 'SHOW_MORE_MENU') {
      const others = available.filter((m) => Number(m.id) !== Number(session.lastDishId));
      const list = others.length > 0 ? others : available;
      replyText = list.length > 0
        ? `${whenLang(lang, {
            gu: 'આ ઉપરાંત અમારી પાસે આ વાનગીઓ છે:',
            gu_roman: 'Aa uparant amari pase aa dishes che:',
            hi: 'इसके अलावा हमारे पास ये व्यंजन उपलब्ध हैं:',
            hinglish: 'Iske alawa hamare paas ye dishes available hain:',
            en: 'We also have these dishes available:',
          })}\n${list.map(formatItemLine).join('\n')}`
        : whenLang(lang, {
            gu: 'અત્યારે આટલી જ વાનગીઓ ઉપલબ્ધ છે.',
            gu_roman: 'Atyare aatli j dishes available che.',
            hi: 'अभी यही व्यंजन उपलब्ध हैं।',
            hinglish: 'Abhi yahi dishes available hain.',
            en: 'These are all the dishes currently available.',
          });
    } else if (u.intent === 'LOCATION_REQUEST') {
      const mapsUrl = cfg.googleMapsUrl || `https://www.google.com/maps?q=${cfg.pickupLatitude},${cfg.pickupLongitude}`;
      replyText = `${cfg.businessName}\n${cfg.pickupAddress}\nMaps: ${mapsUrl}`;
    } else if (u.intent === 'TAKEAWAY_PARCEL') {
      session.orderType = 'TAKEAWAY';
      session.address = `Takeaway / Self-pickup at ${cfg.businessName}`;
      session.notes = session.notes ? `${session.notes}, Parcel/Takeaway` : 'Parcel/Takeaway';
      if (session.items.length > 0) {
        session.stage = 'AWAITING_CONFIRMATION';
        const summary = buildSummary(session);
        replyText = whenLang(lang, {
          gu: `પાર્સલ/ટેકઅવે નોંધ્યું છે.\n${summary.text}\nઓર્ડર કન્ફર્મ કરવા "હા" લખો.`,
          gu_roman: `Parcel/Takeaway note karyu che.\n${summary.text}\nOrder confirm karva "Ha" lakho.`,
          hi: `पार्सल/टेकअवे नोट कर लिया है।\n${summary.text}\nकन्फर्म करने के लिए "हाँ" लिखें।`,
          hinglish: `Parcel/Takeaway note kar liya hai.\n${summary.text}\nConfirm karne ke liye "Haan" likhein.`,
          en: `Noted for Parcel/Takeaway.\n${summary.text}\nReply YES to confirm your order.`,
        });
      } else {
        replyText = whenLang(lang, {
          gu: 'પાર્સલ નોંધ્યું છે. તમે કઈ વાનગી ઓર્ડર કરવા માંગો છો?',
          gu_roman: 'Parcel note karyu che. Tame kai dish mangavva mango cho?',
          hi: 'पार्सल नोट कर लिया है। आप क्या ऑर्डर करना चाहेंगे?',
          hinglish: 'Parcel note kar liya hai. Aap kya order karna chahenge?',
          en: 'Noted for Parcel/Takeaway. Which dishes would you like to order?',
        });
      }
    } else if (u.intent === 'NO_MORE_ITEMS') {
      const summary = buildSummary(session);
      if (!session.address) {
        session.stage = 'COLLECTING_ADDRESS';
        replyText = whenLang(lang, {
          gu: `ઠીક છે.\n${summary.text}\nકૃપા કરીને તમારું ડિલિવરી સરનામું મોકલો.`,
          gu_roman: `Thik che.\n${summary.text}\nKrupa karine tamaru delivery address moklo.`,
          hi: `ठीक है।\n${summary.text}\nकृपया अपना डिलीवरी पता भेजें।`,
          hinglish: `Theek hai.\n${summary.text}\nKripya apna delivery address bhejein.`,
          en: `Got it.\n${summary.text}\nPlease share your delivery address.`,
        });
      } else {
        session.stage = 'AWAITING_CONFIRMATION';
        replyText = whenLang(lang, {
          gu: `ઓર્ડર વિગત:\n${summary.text}\nસરનામું: ${session.address}\nકન્ફર્મ કરવા "હા" લખો.`,
          gu_roman: `Order summary:\n${summary.text}\nAddress: ${session.address}\nConfirm karva "Ha" lakho.`,
          hi: `ऑर्डर सारांश:\n${summary.text}\nपता: ${session.address}\nकन्फर्म करने के लिए "हाँ" लिखें।`,
          hinglish: `Theek hai, aapka order summary ye hai:\n${summary.text}\nAddress: ${session.address}\nConfirm karne ke liye "Haan" likhein.`,
          en: `Order summary:\n${summary.text}\nAddress: ${session.address}\nReply YES to confirm your order.`,
        });
      }
    } else if (u.intent === 'MENU_QUESTION') {
      const filtered = u.categoryFilter
        ? available.filter((m) => `${m.category} ${m.name} ${m.description}`.toLowerCase().includes(u.categoryFilter))
        : available;
      const listToShow = filtered.length > 0 ? filtered : available;
      if (listToShow.length === 0) {
        replyText = whenLang(lang, {
          gu: 'મેનુ હમણાં અપડેટ થઈ રહ્યું છે.',
          gu_roman: 'Menu hamna update thai rahyu che.',
          hi: 'मेन्यू अभी अपडेट हो रहा है।',
          hinglish: 'Menu abhi update ho raha hai.',
          en: 'Our menu is currently being updated.',
        });
      } else {
        const byCategory = new Map();
        for (const m of listToShow) {
          const cat = (m.category || 'Specials').trim();
          if (!byCategory.has(cat)) byCategory.set(cat, []);
          byCategory.get(cat).push(m);
        }
        const sections = [];
        for (const [cat, list] of byCategory.entries()) {
          sections.push(`*${cat}*\n${list.map(formatItemLine).join('\n')}`);
        }
        if (listToShow.length === 1) {
          session.lastDishId = listToShow[0].id;
          session.lastDishName = listToShow[0].name;
        }
        const header = whenLang(lang, {
          gu: 'આજે અમારા મેનુમાં આ વાનગીઓ ઉપલબ્ધ છે:',
          gu_roman: 'Aaje amara menu ma aa dishes available che:',
          hi: 'आज हमारे मेन्यू में ये चीज़ें उपलब्ध हैं:',
          hinglish: u.categoryFilter ? `Aaj ye ${u.categoryFilter} dishes available hain:` : 'Aaj ye dishes available hain:',
          en: u.categoryFilter ? `These ${u.categoryFilter} dishes are currently available:` : 'These dishes are currently available:',
        });
        const footer = whenLang(lang, {
          gu: 'તમે શું મંગાવવા માંગો છો?',
          gu_roman: 'Tame shu mangavva mango cho?',
          hi: 'आप क्या ऑर्डर करना चाहेंगे?',
          hinglish: 'Aap kya order karna chahenge?',
          en: 'What would you like to order?',
        });
        replyText = `${header}\n\n${sections.join('\n\n')}\n\n${footer}`;
      }
    } else if (u.intent === 'PRICE_QUESTION') {
      if (u.items.length > 0) {
        session.lastDishId = u.items[0].menuItemId;
        session.lastDishName = u.items[0].name;
        const lines = u.items.map((it) => {
          const dbItem = available.find((m) => Number(m.id) === Number(it.menuItemId));
          return dbItem ? formatItemLine(dbItem) : `• ${it.name} — ${formatRupees(it.pricePaise)}`;
        });
        replyText = `Latest prices from ${cfg.businessName}:\n${lines.join('\n')}\nReply with quantity to order (e.g. 2 ${u.items[0].name}).`;
      } else if (session.items.length > 0 && /\b(total|bill|hua)\b/i.test(bodyText)) {
        const summary = buildSummary(session);
        replyText = `${summary.text}${session.address ? `\nAddress: ${session.address}\nReply YES to confirm.` : ''}`;
      } else if (session.lastDishId) {
        const remembered = available.find((m) => Number(m.id) === Number(session.lastDishId));
        if (remembered) {
          replyText = `${formatItemLine(remembered)}\nHow many plates would you like to order?`;
        } else {
          replyText = available.length > 0 ? `Current menu prices:\n${available.map(formatItemLine).join('\n')}` : `Menu is currently being updated.`;
        }
      } else {
        replyText = available.length > 0 ? `Current menu prices:\n${available.map(formatItemLine).join('\n')}` : `Menu is currently being updated.`;
      }
    } else if (u.intent === 'UNAVAILABLE_DISH') {
      const names = u.unavailableMatches.map((m) => m.name).join(', ');
      replyText = `Sorry, ${names} is currently unavailable right now. Send 'menu' to see what's fresh & available today!`;
    } else if (u.intent === 'AMBIGUOUS_DISH') {
      const opts = u.ambiguousMatches.map(formatItemLine).join('\n');
      replyText = `Which dish would you like?\n${opts}\nPlease reply with the dish name and quantity.`;
    } else if (u.intent === 'ORDER_ITEMS') {
      for (const it of u.items) {
        // Always re-verify price against live DB menu item
        const live = available.find((m) => Number(m.id) === Number(it.menuItemId));
        if (!live) continue;
        const variants = parseJsonSafe(live.variantsJson, []);
        const matchedVar = it.variant ? variants.find((v) => String(v.name).toLowerCase() === String(it.variant).toLowerCase()) : null;
        const verifiedPrice = matchedVar ? Number(matchedVar.pricePaise) : Number(live.pricePaise);
        const existing = session.items.find((x) => Number(x.menuItemId) === Number(live.id) && (x.variant || null) === (it.variant || null));
        if (existing) {
          existing.quantity = u.replaceQty ? it.quantity : existing.quantity + it.quantity;
          existing.pricePaise = verifiedPrice;
        } else {
          session.items.push({
            menuItemId: live.id,
            name: live.name,
            variant: it.variant || null,
            pricePaise: verifiedPrice,
            quantity: it.quantity,
          });
        }
        session.lastDishId = live.id;
        session.pendingDishId = null;
        session.lastDishName = live.name;
      }
      if (u.cookingNote) {
        session.notes = session.notes ? `${session.notes}, ${u.cookingNote}` : u.cookingNote;
      }
      if (!session.customerName && conv.customerName && conv.customerName !== conv.customerPhone) {
        session.customerName = conv.customerName;
      }
      const summary = buildSummary(session);
      if (!session.address) {
        session.stage = 'COLLECTING_ADDRESS';
        replyText = `Added to your order:\n${summary.text}\n\nAur kuch chahiye, ya delivery address bhejein?`;
      } else {
        session.stage = 'AWAITING_CONFIRMATION';
        replyText = `Order summary:\n${summary.text}\nAddress: ${session.address}\nReply YES to confirm your order.`;
      }
    } else if (u.intent === 'COOKING_NOTE') {
      session.notes = session.notes ? `${session.notes}, ${u.cookingNote}` : u.cookingNote;
      const summary = buildSummary(session);
      replyText = `Noted (${u.cookingNote})! Updated order:\n${summary.text}${session.address ? `\nAddress: ${session.address}\nReply YES to confirm.` : '\nPlease share your delivery address.'}`;
    } else if (u.intent === 'REMOVE_ITEMS') {
      if (u.items.length > 0) {
        const removeIds = new Set(u.items.map((x) => Number(x.menuItemId)));
        session.items = session.items.filter((x) => !removeIds.has(Number(x.menuItemId)));
      } else {
        session.items = [];
      }
      if (session.items.length === 0) {
        session.stage = 'NEW';
        replyText = `Removed from your cart. Your order cart is now empty — send 'menu' to browse dishes again.`;
      } else {
        const summary = buildSummary(session);
        replyText = `Updated order:\n${summary.text}${session.address ? `\nAddress: ${session.address}\nReply YES to confirm.` : '\nPlease share your delivery address.'}`;
      }
    } else if (u.intent === 'CANCEL_ORDER') {
      if (session.items.length > 0 && session.stage !== 'SUBMITTED') {
        session.items = [];
        session.notes = '';
        session.stage = 'CANCELLED';
        replyText = `Your draft order has been cancelled. Let us know anytime if you'd like to order again!`;
      } else {
        const latest = await db.get(
          'SELECT * FROM orders WHERE "customerPhone" = ? ORDER BY "createdAt" DESC LIMIT 1',
          [conv.customerPhone],
        );
        if (latest && ['NEW', 'CONFIRMED', 'PENDING_OWNER_CONFIRMATION', 'AWAITING_CONFIRMATION'].includes(latest.status)) {
          await db.run('UPDATE orders SET status = ?, "updatedAt" = ? WHERE id = ?', ['CANCELLED', Date.now(), latest.id]);
          await emitNotification({
            eventKey: `order:cancel:${latest.id}`,
            category: 'ORDER',
            eventType: 'ORDER_CANCELLED',
            priority: 'HIGH',
            title: `Order Cancelled · ${latest.orderNumber}`,
            body: `${conv.customerPhone} cancelled via WhatsApp`,
            order: latest,
          });
          replyText = `Order ${latest.orderNumber} has been cancelled as requested.`;
        } else if (latest && latest.status !== 'CANCELLED' && latest.status !== 'DELIVERED') {
          await triggerTakeover({
            conversationId: conv.id,
            order: latest,
            reason: 'CANCELLATION_REQUEST',
            reasonDetail: `Customer asked to cancel order ${latest.orderNumber} while status is ${latest.status}`,
            lastCustomerMessage: bodyText,
            lastCompletedStep: `Order ${latest.orderNumber} in ${latest.status}`,
            requiredAction: 'Review cancellation request with kitchen',
            incidentKey: `cancel:${latest.id}`,
          });
          replyText = `Your order ${latest.orderNumber} is already in ${latest.status}. I've alerted our owner immediately to assist you.`;
        } else {
          replyText = `No active order found to cancel. Send 'menu' anytime to start a new order.`;
        }
      }
    } else if (u.intent === 'ORDER_STATUS') {
      const latest = await db.get(
        'SELECT * FROM orders WHERE "customerPhone" = ? ORDER BY "createdAt" DESC LIMIT 1',
        [conv.customerPhone],
      );
      if (!latest) {
        replyText = `You don't have an active order yet. Send 'menu' to browse our dishes!`;
      } else {
        replyText = `Order ${latest.orderNumber} status: ${latest.status}\nTotal: ${formatRupees(latest.totalPaise)}${latest.porterTrackingUrl ? `\nTrack delivery: ${latest.porterTrackingUrl}` : ''}`;
      }
    } else if (u.intent === 'DELIVERY_QUESTION') {
      const latest = await db.get(
        'SELECT * FROM orders WHERE "customerPhone" = ? ORDER BY "createdAt" DESC LIMIT 1',
        [conv.customerPhone],
      );
      if (latest && latest.status !== 'DELIVERED' && latest.status !== 'CANCELLED') {
        replyText = `Order ${latest.orderNumber} is currently ${latest.status}. Delivery via Porter typically takes 35–55 mins total.${latest.porterTrackingUrl ? `\nTrack: ${latest.porterTrackingUrl}` : ''}`;
      } else {
        replyText = `We deliver across Ahmedabad from ${cfg.pickupAddress} via Porter. Typical delivery takes 35–55 mins after preparation.`;
      }
    } else if (u.intent === 'PROVIDE_ADDRESS') {
      session.address = u.address;
      if (session.items.length === 0) {
        session.stage = 'COLLECTING_ITEMS';
        replyText = 'Address noted! Now tell us which dishes you would like to order.';
      } else {
        session.stage = 'AWAITING_CONFIRMATION';
        const summary = buildSummary(session);
        replyText = `Got your address: ${session.address}.\n${summary.text}\nReply YES to confirm & place the order.`;
      }
    } else if (u.intent === 'CONFIRM_YES' && session.items.length > 0 && session.address) {
      const created = await createOrderFromSession(conv, session);
      session = { stage: 'SUBMITTED', items: [], notes: '', orderType: null, pendingDishId: null, language: lang, customerName: conv.customerName, address: null, turns: session.turns };
      replyText = whenLang(lang, {
        gu: `ઓર્ડર કન્ફર્મ થઈ ગયો છે.\nOrder ID: ${created.orderNumber}\nTotal: ${formatRupees(created.totalPaise)}`,
        gu_roman: `Order confirm thai gayo che.\nOrder ID: ${created.orderNumber}\nTotal: ${formatRupees(created.totalPaise)}`,
        hi: `ऑर्डर कन्फर्म हो गया है।\nOrder ID: ${created.orderNumber}\nTotal: ${formatRupees(created.totalPaise)}`,
        hinglish: `Order confirm ho gaya hai.\nOrder ID: ${created.orderNumber}\nTotal: ${formatRupees(created.totalPaise)}`,
        en: `Order Confirmed!\nOrder ID: ${created.orderNumber}\nTotal: ${formatRupees(created.totalPaise)}\nOur kitchen has received your order.`,
      });
    } else if (u.naturalReply) {
      replyText = u.naturalReply;
    } else {
      replyText = whenLang(lang, {
        gu: 'તમે કઈ વાનગી ઓર્ડર કરવા માંગો છો? મેનુ જોવા માટે "menu" લખો.',
        gu_roman: 'Tame kai dish order karva mango cho? Menu jova mate "menu" lakho.',
        hi: 'आप क्या ऑर्डर करना चाहेंगे? मेन्यू देखने के लिए "menu" लिखें।',
        hinglish: 'Aap kya order karna chahenge? Menu dekhne ke liye "menu" likhein.',
        en: `How can I help with your order from ${cfg.businessName}? Ask for the 'menu' or share dish names.`,
      });
    }

    // Step 8: Verify outgoing reply before sending
    const customerUsedBhai = /\bbhai\b/i.test(bodyText);
    if (!customerUsedBhai) {
      replyText = replyText.replace(/\b(bhai|sir)\b[,!]?\s*/gi, '').trim();
    }
    replyText = replyText.replace(/[\u{1F300}-\u{1FAFF}]/gu, '').replace(/\s{2,}/g, ' ').trim();
    if (!replyText) {
      replyText = whenLang(lang, {
        gu: 'તમે શું ઓર્ડર કરવા માંગો છો?',
        gu_roman: 'Tame shu order karva mango cho?',
        hi: 'आप क्या ऑर्डर करना चाहेंगे?',
        hinglish: 'Aap kya order karna chahenge?',
        en: 'How can I help with your order?',
      });
    }

    await db.run('UPDATE conversations SET "agentSessionJson" = ? WHERE id = ?', [JSON.stringify(session), conv.id]);
    const sendRes = await sendWhatsAppText(cfg, conv.customerPhone, replyText);
    if (!sendRes.ok && !sendRes.dryRun) {
      await triggerTakeover({
        conversationId: conv.id,
        reason: 'WHATSAPP_API_FAILURE',
        reasonDetail: sendRes.error || 'Meta send failed',
        lastCustomerMessage: bodyText,
        lastCompletedStep: `Prepared AI reply`,
        requiredAction: 'Reply manually on WhatsApp Business',
        incidentKey: `wa-send:${conv.id}:${wamid}`,
        isSystemError: true,
      });
    }
    await appendMessage(conv.id, 'OUTGOING', 'AI', replyText, null, sendRes.status);
    return { reply: replyText, sendStatus: sendRes.status };
  }

  async function processWhatsAppWebhook(payload) {
    const entries = payload?.entry;
    if (!Array.isArray(entries)) return { ok: false, status: 400, error: 'Missing entry array' };
    const results = [];

    for (const entry of entries) {
      for (const change of entry?.changes || []) {
        const value = change?.value || {};
        const contactsMap = new Map();
        for (const c of value.contacts || []) {
          if (c?.wa_id) contactsMap.set(c.wa_id, c?.profile?.name || '');
        }
        for (const m of value.messages || []) {
          const wamid = m?.id || `wh.${Date.now()}`;
          const dedupe = await db.insert(
            'webhook_dedupe',
            { dedupeKey: `wa:${wamid}`, source: 'WHATSAPP', createdAt: Date.now() },
            { ignoreConflict: true, hasId: false },
          );
          if (!dedupe.inserted) {
            results.push({ wamid, duplicate: true });
            continue;
          }
          const fromPhone = normalizeIndianPhone(m?.from) || m?.from;
          const bodyText =
            m?.text?.body ||
            m?.interactive?.button_reply?.id ||
            m?.interactive?.list_reply?.id ||
            '';
          if (!fromPhone || !bodyText.trim()) continue;

          if (fromPhone === cfg.chefWhatsAppNumber) {
            const chefOutcome = await handleChefMessage(bodyText);
            await db.run('UPDATE webhook_dedupe SET summary = ? WHERE "dedupeKey" = ?', [
              JSON.stringify(chefOutcome),
              `wa:${wamid}`,
            ]);
            results.push({ wamid, role: 'CHEF', ...chefOutcome });
            continue;
          }

          const contactName = contactsMap.get(m.from) || fromPhone;
          const conv = await findOrCreateConversation(fromPhone, contactName);
          await appendMessage(conv.id, 'INCOMING', 'CUSTOMER', bodyText, `wa-in:${wamid}`);
          const custOutcome = await processCustomerMessage(conv, bodyText, wamid);
          results.push({ wamid, role: 'CUSTOMER', conversationId: conv.id, ...custOutcome });
        }
      }
    }
    return { ok: true, results };
  }

  async function processPaymentWebhook(payload) {
    const orderNumber = String(payload?.order_number || '').trim();
    const txId = String(payload?.transaction_id || '').trim();
    const status = String(payload?.status || '').toUpperCase().trim();
    const amountPaise = Number(payload?.amount_paise ?? -1);
    if (!orderNumber || !txId) return { ok: false, status: 400, error: 'Missing order_number or transaction_id' };

    const order = await db.get('SELECT * FROM orders WHERE UPPER(REPLACE("orderNumber", \'-\', \'\')) = UPPER(REPLACE(?, \'-\', \'\'))', [
      orderNumber,
    ]);
    if (!order) return { ok: false, status: 404, error: `Order ${orderNumber} not found` };
    if (order.status === 'CANCELLED') return { ok: false, status: 400, error: 'Cancelled orders cannot be paid' };

    const existingTx = await db.get('SELECT * FROM payment_records WHERE "gatewayTransactionId" = ?', [txId]);
    if (existingTx && existingTx.status === 'VERIFIED') {
      return { ok: false, status: 409, error: `Duplicate transaction_id ${txId}` };
    }

    const now = Date.now();
    if (status === 'FAILED' || status === 'DECLINED' || amountPaise !== Number(order.totalPaise)) {
      const failReason =
        amountPaise !== Number(order.totalPaise)
          ? `Amount mismatch: expected ${order.totalPaise}, got ${amountPaise}`
          : payload?.failure_reason || `Gateway status ${status}`;
      await db.insert(
        'payment_records',
        {
          orderId: order.id,
          orderNumber: order.orderNumber,
          customerPhone: order.customerPhone,
          amountPaise: Math.max(0, amountPaise),
          method: 'GATEWAY_WEBHOOK',
          status: 'FAILED',
          gatewayTransactionId: txId,
          dedupeKey: `payfail:${order.id}:${now}`,
          failureReason: failReason,
          createdAt: now,
          updatedAt: now,
        },
        { ignoreConflict: true, hasId: true },
      );
      await db.run('UPDATE orders SET "paymentStatus" = ?, "paymentReference" = ?, "updatedAt" = ? WHERE id = ?', [
        'PAYMENT_FAILED',
        txId,
        now,
        order.id,
      ]);
      const updated = await db.get('SELECT * FROM orders WHERE id = ?', [order.id]);
      await emitNotification({
        eventKey: `payfail:${order.id}:${txId}`,
        category: 'PAYMENT',
        eventType: 'PAYMENT_FAILED',
        priority: 'CRITICAL',
        title: `Payment Failed · ${order.orderNumber}`,
        body: failReason,
        order: updated,
      });
      if (order.conversationId) {
        await triggerTakeover({
          conversationId: order.conversationId,
          reason: 'PAYMENT_VERIFICATION_FAILED',
          reasonDetail: failReason,
          lastCustomerMessage: '',
          lastCompletedStep: `Payment check for ${order.orderNumber}`,
          requiredAction: 'Verify payment manually or request customer to retry',
          order: updated,
          incidentKey: `pay-fail:${order.id}:${txId}`,
        });
      }
      return { ok: false, status: 422, error: failReason };
    }

    if (!['CAPTURED', 'PAID', 'SUCCESS', 'VERIFIED'].includes(status)) {
      return { ok: false, status: 400, error: `Unsupported payment status ${status}` };
    }

    await db.insert(
      'payment_records',
      {
        orderId: order.id,
        orderNumber: order.orderNumber,
        customerPhone: order.customerPhone,
        amountPaise,
        method: 'GATEWAY_WEBHOOK',
        status: 'VERIFIED',
        gatewayTransactionId: txId,
        dedupeKey: `tx:${txId}`,
        verifiedAt: now,
        verifiedBy: 'GATEWAY_WEBHOOK',
        createdAt: now,
        updatedAt: now,
      },
      { ignoreConflict: true, hasId: true },
    );
    await db.run(
      'UPDATE orders SET "paymentStatus" = ?, "paidAmountPaise" = ?, "paymentVerifiedAt" = ?, "paymentReference" = ?, "updatedAt" = ? WHERE id = ?',
      ['PAID_VERIFIED', amountPaise, now, txId, now, order.id],
    );
    const paidOrder = await db.get('SELECT * FROM orders WHERE id = ?', [order.id]);
    await emitNotification({
      eventKey: `payok:${order.id}:${txId}`,
      category: 'PAYMENT',
      eventType: 'PAYMENT_RECEIVED_VERIFIED',
      priority: 'HIGH',
      title: `Payment Received & Verified · ${order.orderNumber}`,
      body: `TX ${txId} · ${formatRupees(amountPaise)}`,
      order: paidOrder,
      amountPaise,
    });
    return { ok: true, orderNumber: order.orderNumber, paymentStatus: 'PAID_VERIFIED', verifiedAmountPaise: amountPaise };
  }

  async function applyTakeoverAction(incidentId, action, payload = {}) {
    const inc = await db.get('SELECT * FROM takeover_incidents WHERE id = ?', [incidentId]);
    if (!inc) return { ok: false, status: 404, error: 'Incident not found' };
    const now = Date.now();
    const act = String(action || '').toUpperCase();
    if (act === 'TAKE_OVER') {
      await db.run(
        'UPDATE takeover_incidents SET state = ?, "takenOverBy" = ?, "takenOverAt" = COALESCE("takenOverAt", ?), "updatedAt" = ? WHERE id = ?',
        ['HUMAN_HANDLING', payload.actor || 'Owner', now, now, incidentId],
      );
      await db.run('UPDATE conversations SET "workflowState" = ?, "manualTakeover" = 1, "takeoverBy" = ? WHERE id = ?', [
        'HUMAN_HANDLING',
        payload.actor || 'Owner',
        inc.conversationId,
      ]);
    } else if (act === 'ASSIGN') {
      const agent = String(payload.agentName || '').trim();
      if (!agent) return { ok: false, status: 400, error: 'agentName is required' };
      await db.run('UPDATE takeover_incidents SET state = ?, "assignedAgent" = ?, "updatedAt" = ? WHERE id = ?', [
        'HUMAN_ASSIGNED',
        agent,
        now,
        incidentId,
      ]);
      await db.run('UPDATE conversations SET "workflowState" = ?, "assignedAgentName" = ?, "manualTakeover" = 1 WHERE id = ?', [
        'HUMAN_ASSIGNED',
        agent,
        inc.conversationId,
      ]);
    } else if (act === 'WAITING') {
      await db.run('UPDATE takeover_incidents SET state = ?, "updatedAt" = ? WHERE id = ?', ['WAITING_FOR_CUSTOMER', now, incidentId]);
      await db.run('UPDATE conversations SET "workflowState" = ? WHERE id = ?', ['WAITING_FOR_CUSTOMER', inc.conversationId]);
    } else if (act === 'RESOLVE') {
      await db.run('UPDATE takeover_incidents SET state = ?, "resolvedBy" = ?, "resolvedAt" = ?, "updatedAt" = ? WHERE id = ?', [
        'RESOLVED',
        payload.actor || 'Owner',
        now,
        now,
        incidentId,
      ]);
      await db.run('UPDATE conversations SET "workflowState" = ? WHERE id = ?', ['RESOLVED', inc.conversationId]);
    } else if (act === 'RESUME_AI') {
      await db.run(
        'UPDATE takeover_incidents SET state = ?, "resolvedBy" = COALESCE("resolvedBy", ?), "resolvedAt" = COALESCE("resolvedAt", ?), "updatedAt" = ? WHERE id = ?',
        ['RESOLVED', payload.actor || 'Owner', now, now, incidentId],
      );
      await db.run(
        `UPDATE conversations
         SET "workflowState" = 'AI_RESUMED', "manualTakeover" = 0, "failedUnderstandCount" = 0, "takeoverReason" = '', "activeIncidentKey" = NULL
         WHERE id = ?`,
        [inc.conversationId],
      );
    } else {
      return { ok: false, status: 400, error: `Unknown action: ${action}` };
    }
    return { ok: true, incident: await db.get('SELECT * FROM takeover_incidents WHERE id = ?', [incidentId]) };
  }

  async function getDashboardSync() {
    const today = startOfTodayMs();
    const verifiedTurnoverRow = await db.get(
      `SELECT COALESCE(SUM("paidAmountPaise"), 0) AS s FROM orders WHERE "paymentStatus" = 'PAID_VERIFIED' AND COALESCE("paymentVerifiedAt", "updatedAt") >= ?`,
      [today],
    );
    const totalOrdersRow = await db.get('SELECT COUNT(*) AS c FROM orders');
    const paidOrdersRow = await db.get(`SELECT COUNT(*) AS c FROM orders WHERE "paymentStatus" = 'PAID_VERIFIED'`);
    const unpaidOrdersRow = await db.get(
      `SELECT COUNT(*) AS c FROM orders WHERE "paymentStatus" != 'PAID_VERIFIED' AND status != 'CANCELLED'`,
    );
    const pendingOrdersRow = await db.get(`SELECT COUNT(*) AS c FROM orders WHERE status NOT IN ('DELIVERED','CANCELLED')`);
    const completedOrdersRow = await db.get(`SELECT COUNT(*) AS c FROM orders WHERE status = 'DELIVERED'`);
    const avgVerifiedRow = await db.get(
      `SELECT COALESCE(AVG("paidAmountPaise"), 0) AS a FROM orders WHERE "paymentStatus" = 'PAID_VERIFIED' AND "paidAmountPaise" > 0`,
    );
    const porterBookingsRow = await db.get(
      `SELECT COUNT(*) AS c FROM orders WHERE "deliveryStatus" IN ('BOOKED','PICKED_UP','DELIVERED')`,
    );
    const kitchenRow = await db.get(`SELECT value FROM kv_settings WHERE key = 'kitchenStatus'`);
    const aiRow = await db.get(`SELECT value FROM kv_settings WHERE key = 'aiStatus'`);

    const [menu, orders, conversations, messages, payments, takeovers, notifications] = await Promise.all([
      db.all('SELECT * FROM menu_items ORDER BY category, name'),
      db.all('SELECT * FROM orders ORDER BY "createdAt" DESC LIMIT 100'),
      db.all('SELECT * FROM conversations ORDER BY "lastMessageAt" DESC LIMIT 100'),
      db.all('SELECT * FROM messages ORDER BY "createdAt" ASC LIMIT 500'),
      db.all('SELECT * FROM payment_records ORDER BY "createdAt" DESC LIMIT 100'),
      db.all('SELECT * FROM takeover_incidents ORDER BY "createdAt" DESC LIMIT 100'),
      db.all('SELECT * FROM owner_notifications ORDER BY "createdAt" DESC LIMIT 150'),
    ]);

    return {
      syncedAt: Date.now(),
      businessName: cfg.businessName,
      businessWhatsAppNumber: cfg.businessWhatsAppNumber,
      chefWhatsAppNumber: cfg.chefWhatsAppNumber,
      pickupAddress: cfg.pickupAddress,
      pickupLatitude: cfg.pickupLatitude,
      pickupLongitude: cfg.pickupLongitude,
      googleMapsUrl: `https://www.google.com/maps?cid=${cfg.googleBusinessLocationId || '3110263210559690984'}`,
      kitchenStatus: kitchenRow?.value || 'OPEN',
      aiStatus: aiRow?.value || 'ACTIVE',
      dryRun: cfg.dryRun,
      dashboard: {
        verifiedTurnoverTodayPaise: Number(verifiedTurnoverRow?.s || 0),
        totalOrdersAllTime: Number(totalOrdersRow?.c || 0),
        paidOrdersCount: Number(paidOrdersRow?.c || 0),
        unpaidOrdersCount: Number(unpaidOrdersRow?.c || 0),
        pendingOrdersCount: Number(pendingOrdersRow?.c || 0),
        completedOrdersCount: Number(completedOrdersRow?.c || 0),
        averageVerifiedOrderValuePaise: Math.round(Number(avgVerifiedRow?.a || 0)),
        porterBookingsCount: Number(porterBookingsRow?.c || 0),
      },
      menu,
      orders,
      conversations,
      messages,
      payments,
      takeovers,
      notifications,
    };
  }

  return {
    processWhatsAppWebhook,
    processPaymentWebhook,
    applyTakeoverAction,
    getDashboardSync,
    emitNotification,
  };
}
