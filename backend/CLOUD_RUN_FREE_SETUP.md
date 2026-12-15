# ₹0/Month Cloud Setup Guide — Google Cloud Run + Neon Free PostgreSQL

Everything in `backend/` is already configured for **Google Cloud Run Always Free + Neon Free PostgreSQL**, with zero-secret environment injection and `DRY_RUN=true` safety by default.

## 1. Free-Tier Limits & Important Billing Rules (Honest Breakdown)

| Service | Free Allowance | Will It Charge Automatically? |
|---|---|---|
| **Neon Free PostgreSQL** | **1 GB** storage, **100 compute hours/mo**, **5 GB egress**, never pauses after 7 days (wakes in ~0.3s) | **No credit card required.** Hard-capped at ₹0 (suspends until reset if exceeded). |
| **Google Cloud Run Always Free** | **2,000,000 requests/mo**, **180,000 vCPU-sec**, **360,000 GiB-sec**, **1 GiB egress/mo** (`us-central1` Tier 1) | **Requires linking a Google Cloud Billing Account (card)** for verification. Staying within free limits costs **₹0/month**. Exceeding free quotas charges pay-as-you-go unless budget/instance caps are enforced. |

### Safety Caps Already Built Into `cloudrun-deploy.ps1`
- `--region us-central1` (Always Free Tier 1 baseline region)
- `--min-instances 0` (scales to zero when idle -> uses ₹0 compute overnight!)
- `--max-instances 1` (prevents traffic spikes from spinning up multiple paid containers)
- `--memory 512Mi --cpu 1 --concurrency 80`

## 2. Step-by-Step Setup (No Coding Required)

### Step A: Create Your Free Neon PostgreSQL Database (2 minutes, No Card Needed)
1. Go to **neon.tech** -> **Sign up** with Google/GitHub.
2. Click **Create Project** -> name it `sapnas-kitchen`, region **US East (Ohio)** / **Asia Pacific (Singapore)**.
3. Copy the **Connection string** (`postgresql://...?sslmode=require`) -> this is your `DATABASE_URL`.

### Step B: Set Google Cloud Budget Alert & Enable Cloud Run (3 minutes)
1. Open **console.cloud.google.com** -> Create/Select project (e.g. `sapnas-kitchen-ai`).
2. Open **Billing -> Budgets & alerts -> Create Budget**:
   - Set Amount: **₹50** (or **$1**), alert at **10%, 50%, 100%** to your email.
3. Deploy `backend/` using Cloud Run (`cloudrun-deploy.ps1`) or Google Cloud Console **Cloud Run -> Deploy from Source / GitHub** with:
   - Container port: **8080**
   - Authentication: **Allow unauthenticated invocations** *(required so Meta WhatsApp & Payment gateways can deliver webhooks — your `/api/*` dashboard routes stay 100% locked behind `BACKEND_API_TOKEN`!)*
   - Minimum instances: **0**, Maximum instances: **1**, Memory: **512 MiB**
   - Region: **us-central1**

### Step C: Set Secrets in Cloud Run (`Edit & Deploy New Revision -> Variables & Secrets`)
Paste from your environment settings:
- `DATABASE_URL` = *(your Neon URI)*
- `DRY_RUN` = `true` *(keep true until test webhook passes, then switch to `false` when ready for customers)*
- `BACKEND_API_TOKEN` = *(strong random password)*
- `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_PHONE_NUMBER_ID`, `META_APP_SECRET`, `WHATSAPP_VERIFY_TOKEN`
- `GEMINI_API_KEY`, `PORTER_API_KEY`, `PAYMENT_WEBHOOK_SECRET`, `MERCHANT_UPI_ID`

### Step D: Connect Meta Webhook URL
1. Copy your Google-managed Cloud Run HTTPS URL (looks like `https://sapnas-kitchen-ai-xxxx-uc.a.run.app`).
2. In **developers.facebook.com -> WhatsApp -> Configuration -> Webhook**:
   - **Callback URL:** `https://YOUR-CLOUD-RUN-URL/webhook/whatsapp`
   - **Verify Token:** `WHATSAPP_VERIFY_TOKEN`
   - Subscribe to **messages**.
3. Open **Sapna's Kitchen AI** on Android -> **Settings -> Cloud & Meta Setup** -> paste your Cloud Run URL & `BACKEND_API_TOKEN`.
