# 24/7 Cloud Hosting Guide — Sapna's Kitchen AI (Non-Technical Quick Start)

Your backend code (`backend/`) already includes everything needed for 24/7 cloud operation:
- Official Meta WhatsApp Cloud API webhook verification & SHA-256 signature verification
- Persistent SQLite database (`/app/data/sapnas_kitchen.db`)
- AI ordering agent, Chef WhatsApp dispatch (`+91 74900 70723`), Porter API integration, Verified Payment reconciliation, and Owner Notification alerts

## Only 3 Manual Steps Needed From You

### Step 1: Deploy Backend to Cloud (Render.com — easiest 1-click option)
1. Push this repository (`sapnas-kitchen-ai`) to GitHub (private repo recommended).
2. Create a free/starter account on **Render.com** -> click **New +** -> **Blueprint** -> select your GitHub repo.
3. Render automatically reads `backend/render.yaml` and generates `BACKEND_API_TOKEN` & `WHATSAPP_VERIFY_TOKEN` for you.
4. Once deployed, copy:
   - Your **Cloud URL** (example: `https://sapnas-kitchen-ai-backend.onrender.com`)
   - Your **BACKEND_API_TOKEN** (from Render -> Environment)

### Step 2: Connect Meta WhatsApp Business Cloud API
1. Go to **developers.facebook.com** -> **My Apps** -> **Create App** -> select **Other** -> **Business** -> add **WhatsApp**.
2. Link your Business WhatsApp Number (`+91 88660 21829`) and obtain:
   - **Permanent System User Access Token** (`WHATSAPP_ACCESS_TOKEN`)
   - **Phone Number ID** (`WHATSAPP_PHONE_NUMBER_ID`)
   - **App Secret** from App Settings -> Basic (`META_APP_SECRET`)
3. Paste those into Render -> Environment Variables.
4. In Meta App Dashboard -> **WhatsApp -> Configuration -> Webhook -> Edit**:
   - **Callback URL:** `https://YOUR-RENDER-URL.onrender.com/webhook/whatsapp`
   - **Verify Token:** copy `WHATSAPP_VERIFY_TOKEN` from Render
   - Click **Verify and Save**, then **Subscribe** to the `messages` field.

### Step 3: Paste Your Cloud URL & Token Into the Android App
1. Open **Sapna's Kitchen AI** on your phone.
2. Tap **Settings -> Cloud & Meta Setup** (or the Setup checklist).
3. Enter your **Backend Cloud URL** + **Owner API Token**, then tap **Verify & Auto-Sync**.
   The dashboard will immediately load live orders, verified turnover, notifications, and AI takeovers automatically.
