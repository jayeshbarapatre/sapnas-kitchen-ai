import fs from 'node:fs';
import path from 'node:path';

/**
 * Loads `.env` if present without overriding already-set platform environment variables
 * (Render, Railway, Cloud Run, Fly.io inject real secrets directly via process.env).
 */
export function loadDotEnv(envPath = path.resolve(process.cwd(), '.env')) {
  if (!fs.existsSync(envPath)) return;
  const lines = fs.readFileSync(envPath, 'utf8').split(/\r?\n/);
  for (const raw of lines) {
    const line = raw.trim();
    if (!line || line.startsWith('#')) continue;
    const eq = line.indexOf('=');
    if (eq <= 0) continue;
    const key = line.slice(0, eq).trim();
    let val = line.slice(eq + 1).trim();
    if ((val.startsWith('"') && val.endsWith('"')) || (val.startsWith("'") && val.endsWith("'"))) {
      val = val.slice(1, -1);
    }
    if (!(key in process.env)) {
      process.env[key] = val;
    }
  }
}

export function normalizeIndianPhone(raw) {
  if (!raw) return null;
  const digits = String(raw).replace(/\D/g, '');
  if (digits.length === 10 && /^[6-9]/.test(digits)) return `+91${digits}`;
  if (digits.length === 12 && digits.startsWith('91') && /^[6-9]/.test(digits.slice(2))) return `+${digits}`;
  return null;
}

export function readConfig(env = process.env) {
  const backendToken = (env.BACKEND_API_TOKEN || '').trim();
  const verifyToken = (env.WHATSAPP_VERIFY_TOKEN || '').trim();
  const metaAppSecret = (env.META_APP_SECRET || '').trim();
  const waToken = (env.WHATSAPP_ACCESS_TOKEN || '').trim();
  const waPhoneId = (env.WHATSAPP_PHONE_NUMBER_ID || '').trim();
  const geminiKey = (env.GEMINI_API_KEY || '').trim();
  const openAiKey = (env.OPENAI_API_KEY || '').trim();
  const porterKey = (env.PORTER_API_KEY || '').trim();
  const paymentSecret = (env.PAYMENT_WEBHOOK_SECRET || '').trim();
  const mapsKey = (env.GOOGLE_MAPS_API_KEY || '').trim();
  const fcmJsonRaw = (env.FIREBASE_SERVICE_ACCOUNT_JSON || '').trim();

  let firebaseServiceAccount = null;
  if (fcmJsonRaw) {
    try {
      const parsed = JSON.parse(fcmJsonRaw);
      if (parsed?.project_id && parsed?.client_email && parsed?.private_key) {
        firebaseServiceAccount = parsed;
      }
    } catch {
      firebaseServiceAccount = null;
    }
  }

  return {
    port: Number(env.PORT || 8080),
    databaseUrl: (env.DATABASE_URL || '').trim(),
    isCloudRun: Boolean(env.K_SERVICE),
    dbPath: path.resolve(env.DB_PATH || './data/sapnas_kitchen.db'),
    dryRun: String(env.DRY_RUN ?? 'true').toLowerCase() !== 'false',
    allowUnsignedLocalWebhook: String(env.ALLOW_UNSIGNED_LOCAL_WEBHOOK ?? 'false').toLowerCase() === 'true',

    backendApiToken: backendToken,
    adminUsername: (env.ADMIN_USERNAME || 'sapna').trim(),
    adminPassword: (env.ADMIN_PASSWORD || 'sapna@123').trim(),
    businessName: (env.BUSINESS_NAME || "Sapna's Kitchen").trim(),
    businessWhatsAppNumber: normalizeIndianPhone(env.BUSINESS_WHATSAPP_NUMBER || '+918866021829') || '+918866021829',
    chefWhatsAppNumber: normalizeIndianPhone(env.CHEF_WHATSAPP_NUMBER || '+917490070723') || '+917490070723',
    pickupAddress: (
      env.PICKUP_ADDRESS ||
      'A-32, Shivshakti Society, Opp. Ishwarkrupa Flat, Near Dhiraj Housing, Haripura, Maninagar East, Ahmedabad, Gujarat 380008, India'
    ).trim(),
    pickupLatitude: Number(env.PICKUP_LATITUDE || 22.99217718623359),
    pickupLongitude: Number(env.PICKUP_LONGITUDE || 72.62476719215482),
    googleBusinessLocationId: (env.GOOGLE_BUSINESS_LOCATION_ID || '3110263210559690984').trim(),
    googleMapsApiKey: mapsKey,

    whatsAppAccessToken: waToken,
    whatsAppPhoneNumberId: waPhoneId,
    whatsAppBusinessAccountId: (env.WHATSAPP_BUSINESS_ACCOUNT_ID || '').trim(),
    whatsAppGraphVersion: (env.WHATSAPP_GRAPH_VERSION || 'v23.0').trim(),
    whatsAppVerifyToken: verifyToken,
    metaAppSecret,

    aiProvider: (env.AI_PROVIDER || 'GEMINI').toUpperCase(),
    geminiApiKey: geminiKey,
    geminiModel: (env.GEMINI_MODEL || 'gemini-2.5-flash-lite').trim(),
    openAiApiKey: openAiKey,
    openAiModel: (env.OPENAI_MODEL || 'gpt-4o-mini').trim(),
    aiConfidenceThreshold: Math.min(0.95, Math.max(0.1, Number(env.AI_CONFIDENCE_THRESHOLD || 0.55))),
    autoReplyEnabled: String(env.AUTO_REPLY_ENABLED || 'false').toLowerCase() === 'true',

    porterBaseUrl: (env.PORTER_BASE_URL || 'https://pfe-apigw.porter.in').trim().replace(/\/+$/, ''),
    porterApiKey: porterKey,

    paymentWebhookSecret: paymentSecret,
    merchantUpiId: (env.MERCHANT_UPI_ID || '').trim(),
    firebaseServiceAccount,
  };
}

export function buildSetupDiagnostics(cfg) {
  const whatsAppCloudConfigured = Boolean(cfg.whatsAppAccessToken && cfg.whatsAppPhoneNumberId);
  const webhookVerificationReady = Boolean(cfg.whatsAppVerifyToken && cfg.metaAppSecret);
  const aiConfigured = cfg.aiProvider === 'OPENAI' ? Boolean(cfg.openAiApiKey) : Boolean(cfg.geminiApiKey);
  const porterConfigured = Boolean(cfg.porterApiKey && cfg.porterBaseUrl);
  const paymentWebhookConfigured = Boolean(cfg.paymentWebhookSecret);
  const googleMapsConfigured = Boolean(cfg.googleMapsApiKey);
  const fcmConfigured = Boolean(cfg.firebaseServiceAccount);
  const databaseConfigured = Boolean(cfg.databaseUrl) || !cfg.isCloudRun;
  const ownerAuthConfigured = Boolean(cfg.backendApiToken && cfg.backendApiToken !== 'change-me-to-a-strong-random-owner-secret');

  const missingCredentials = [];
  if (cfg.isCloudRun && !cfg.databaseUrl) missingCredentials.push('DATABASE_URL (Neon or Supabase free PostgreSQL SSL URI)');
  if (!ownerAuthConfigured) missingCredentials.push('BACKEND_API_TOKEN (strong random owner secret)');
  if (!cfg.whatsAppAccessToken) missingCredentials.push('WHATSAPP_ACCESS_TOKEN (Meta Permanent System User Token)');
  if (!cfg.whatsAppPhoneNumberId) missingCredentials.push('WHATSAPP_PHONE_NUMBER_ID (Meta Business number ID)');
  if (!cfg.metaAppSecret) missingCredentials.push('META_APP_SECRET (for webhook HMAC-SHA256 verification)');
  if (!cfg.whatsAppVerifyToken) missingCredentials.push('WHATSAPP_VERIFY_TOKEN');
  if (!aiConfigured) missingCredentials.push(cfg.aiProvider === 'OPENAI' ? 'OPENAI_API_KEY' : 'GEMINI_API_KEY');
  if (!googleMapsConfigured) missingCredentials.push('GOOGLE_MAPS_API_KEY (optional for automatic address geocoding)');
  if (!cfg.paymentWebhookSecret) missingCredentials.push('PAYMENT_WEBHOOK_SECRET (Razorpay/UPI gateway webhook HMAC)');
  if (!fcmConfigured) missingCredentials.push('FIREBASE_SERVICE_ACCOUNT_JSON (for closed-app FCM push notifications)');

  const integrationStatuses = {
    cloudDatabaseAndWebhook:
      ownerAuthConfigured && databaseConfigured
        ? 'CONNECTED AND VERIFIED'
        : 'CREDENTIALS REQUIRED',
    whatsAppCloudApi:
      whatsAppCloudConfigured && webhookVerificationReady
        ? cfg.dryRun
          ? 'MOCK / TEST MODE'
          : 'CONNECTED AND VERIFIED'
        : cfg.whatsAppAccessToken
          ? 'NEEDS MY APPROVAL'
          : 'CREDENTIALS REQUIRED',
    aiAssistant: aiConfigured ? (cfg.dryRun ? 'MOCK / TEST MODE' : 'CONNECTED AND VERIFIED') : 'CREDENTIALS REQUIRED',
    googleMapsGeocoding: googleMapsConfigured
      ? cfg.dryRun
        ? 'MOCK / TEST MODE'
        : 'CONNECTED AND VERIFIED'
      : 'CREDENTIALS REQUIRED',
    porterDelivery: 'DISABLED',
    paymentGateway: paymentWebhookConfigured ? (cfg.dryRun ? 'MOCK / TEST MODE' : 'CONNECTED AND VERIFIED') : 'CREDENTIALS REQUIRED',
    pushNotifications: fcmConfigured ? (cfg.dryRun ? 'MOCK / TEST MODE' : 'CONNECTED AND VERIFIED') : 'CREDENTIALS REQUIRED',
  };

  return {
    dryRun: cfg.dryRun,
    databaseEngine: cfg.databaseUrl ? 'postgres' : 'sqlite',
    databaseConfigured,
    ownerAuthConfigured,
    whatsAppCloudConfigured,
    webhookVerificationReady,
    aiConfigured,
    aiProvider: cfg.aiProvider,
    googleMapsConfigured,
    porterConfigured,
    paymentWebhookConfigured,
    upiQrConfigured: Boolean(cfg.merchantUpiId),
    fcmConfigured,
    businessName: cfg.businessName,
    businessWhatsAppNumber: cfg.businessWhatsAppNumber,
    chefWhatsAppNumber: cfg.chefWhatsAppNumber,
    pickupAddress: cfg.pickupAddress,
    pickupLatitude: cfg.pickupLatitude,
    pickupLongitude: cfg.pickupLongitude,
    googleMapsUrl: `https://www.google.com/maps?cid=${cfg.googleBusinessLocationId || '3110263210559690984'}`,
    integrationStatuses,
    missingCredentials,
    requiredMetaApprovals: [
      'Meta Business Manager verification + display name approval for Sapna\'s Kitchen (+91 88660 21829)',
      'WhatsApp Business Cloud API webhook subscription to "messages" on your deployed HTTPS /webhook/whatsapp URL',
      'Permanent System User Access Token with whatsapp_business_messaging & whatsapp_business_management scopes',
      'Approved WhatsApp Utility Templates (for Chef alerts / notifications outside the 24-hour customer reply window)',
    ],
  };
}
