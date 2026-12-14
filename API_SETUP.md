# API setup

All keys are optional. The app works for manual order taking without any of them. Keys are entered in **Settings → API configuration**. They are encrypted with the Android Keystore, never shown again in full, never logged, and never included in backups.

Every key has a **Test connection** button that makes a real request. A status of "Connected" is only shown after a real success.

## Google Gemini (default AI provider, free tier)
1. Open **aistudio.google.com** → **Get API key** → **Create API key**. Keep billing **off** on that Google Cloud project to stay on the free tier.
2. In the app open **Settings → AI provider → Google Gemini key and test**. Paste the key (it starts with `AIza`) and tap **Save**, then **Test connection**. The test calls `GET /v1beta/models` (no tokens used) and checks that the selected model is offered to your key.
3. Pick a model under **AI provider → Gemini model**. The default is `gemini-2.5-flash-lite`.
4. Try it in **AI test chat → Live AI**, then tap **Resume AI**.

Limits, usage and the error log are on the **AI provider** screen. See `deliverables/ai-provider/AI_PROVIDER_REPORT.md`.

## OpenAI (optional, paid; AI understanding)
1. Create a key at platform.openai.com → API keys. Billing must be enabled on the account.
2. Paste it into **OpenAI → API key** and tap **Test**. This calls `GET /v1/models`, which uses no tokens.
3. Select **OpenAI** in **Settings → AI provider** to use it. It is never used automatically. Optional: change the model under **Settings → WhatsApp automation → OpenAI model**. The default is `gpt-4o-mini`.

**What the AI is trusted with:** only reading a customer's message into structured data (intent, language, dishes, quantities, name, address). It uses Chat Completions with a strict JSON schema. Prices, totals, availability, confirmation, delivery estimates and the reply wording all come from the app's own rules and your menu.

**Cost:** one short request per incoming customer message while the AI is ACTIVE, capped by the limits on the AI provider screen.

## Google Maps (optional: address → coordinates)
1. In Google Cloud Console, enable the **Geocoding API**, set up billing, and create an API key. Restrict it to the Geocoding API.
2. Paste it into **Google Maps → API key** and tap **Test**.
3. On an order at the *location check* step, **Find from address** fills in the coordinates. You still confirm them with the customer.

Without a key you can still paste a location link the customer shared, or type the coordinates.

## WhatsApp
Message capture uses Android notifications and needs **no API key**. See INSTALLATION.md.

The WhatsApp Cloud API fields (phone number ID, business account ID, access token) can be saved and tested. The test is a read-only call to the Graph API. **The app does not send messages through the Cloud API.** Using it would require moving the business number onto the Cloud API, and that number must not be deregistered from the WhatsApp Business app. Replies are always sent by you from WhatsApp.

## Porter
Porter's partner API is only available to approved business accounts, and its booking and payment flow could not be verified. For that reason:
- **Bookings are always recorded manually.** Book in the Porter app, then tap **Record rider booking** on the order and enter the CRN, rider details, fare and who pays.
- If you have partner API access, enter the base URL and key from Porter and tap **Test**. The test only asks for a **fare quote**; no booking is created.
- The "Porter automation" switch can only be turned on after a successful test. Even then, the app does **not** book riders automatically in this version.
