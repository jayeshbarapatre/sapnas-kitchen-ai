# AI Provider Report: Google Gemini (free tier first)

App version 2.2.0-gemini (versionCode 5). Report date: 14 December 2026.

## 1. Provider, model and pricing

| Item | Value |
|---|---|
| Provider | **Google Gemini API** (`generativelanguage.googleapis.com`, REST `v1beta/models/{model}:generateContent`) |
| Default model | **`gemini-2.5-flash-lite`** |
| Other selectable free-tier models | `gemini-3.1-flash-lite`, `gemini-3.5-flash-lite`, `gemini-3.6-flash`, `gemini-3.8-flash` |
| Pricing tier | **Free tier.** Google's pricing page lists these models as "Free of charge" on the free tier. Billing is never enabled by the app. |
| Paid price if you enable billing (per 1M tokens, in/out) | 2.5 Flash-Lite $0.10 / $0.40 · 3.1 Flash-Lite $0.25 / $1.50 · 3.5 Flash-Lite $0.30 / $2.50 · 3.6 and 3.8 Flash $0.75 / $3.75 until 31 Dec 2026, then $1.50 / $7.50 |
| Free-tier limits | Google publishes these per account in **AI Studio → Rate limits**, not on the docs page. They are per project, and the daily quota resets at midnight Pacific time. |
| Data use | On the free tier, Google states content is used to improve its products. The app sends only the message text, the menu dish names and the order stage. It never sends phone numbers, saved names, addresses or prices. |
| Grok (xAI) | **Not free.** The standing free API tier ended in 2025; only one-time sign-up credits remain. It is listed as "Planned" and cannot be selected. |
| OpenAI | Paid, with no free tier. It is optional and used only if you select it. |

Sources, checked 14 Dec 2026:
- Google's official pricing, rate-limit, error and API-reference pages. `ai.google.dev/gemini-api/docs/pricing` now redirects to `aistudio.google.com/docs/pricing`.
- [eesel.ai xAI pricing guide](https://www.eesel.ai/en/blog/xai-pricing) for Grok.
- Third-party summaries such as [requesty.ai](https://www.requesty.ai/blog/gemini-api-pricing) and [apidog](https://apidog.com/blog/gemini-api-free-tier/), used only as cross-checks.

**Why this default model:** `gemini-2.5-flash-lite` is free on the free tier, and it is the cheapest option if billing is ever turned on. The task is small, extracting intent and dishes as JSON. The connection test confirms whether your key can actually use the model you pick.

## 2. Design

All AI calls go through a single class, `ai/AiGateway.kt`. Provider adapters live in `ai/GeminiLanguageModel.kt` and `ai/LanguageModel.kt` (OpenAI). To add a provider, add an `AiProvider` entry, an adapter and a connection tester. Nothing else changes.

| Rule | How it is enforced |
|---|---|
| AI never sets prices, totals, payment status or Porter links | The model only returns JSON: intent, language, dishes, quantity, name, address. `AgentBrain` builds every reply from your menu and fixed templates in English, Hindi, Hinglish and Gujarati. The model has no field for prices, payment or links. |
| AI never invents menu items | The prompt contains menu names only. The gateway also drops any dish that is not an active menu item, whatever the model returns, and clamps quantities to 1–50. |
| Concise context and low token use | One call per message. No chat history; only the order stage is sent. Messages are cut to 1,000 characters. Output is JSON-only, capped at 300 tokens (adjustable from 64 to 1,024). |
| Request limits | App-side caps are checked before anything leaves the phone. Defaults are 200 per day and 8 per minute. |
| Quota exhausted (HTTP 429, daily) | AI is paused (same as "Pause All AI"), you get a notification, and the event is audited. Further calls that day are refused locally. |
| Per-minute limit hit | A one-minute cool-down. AI is not paused. |
| Invalid key (400 `API_KEY_INVALID` / 401 / 403) | AI is paused and you are notified. |
| Network failure / provider down (5xx) | Logged once. **No retries.** The chat stays with you. |
| No silent paid switching | The gateway never falls back to another provider. Changing provider is a manual owner action, and it pauses AI. |
| Deterministic workflows continue | Menu, orders, kitchen READY commands, Porter and manual replies do not depend on the AI. |
| Key security | Keys are encrypted with the Android Keystore and sent in the `x-goog-api-key` header, never in the URL. They are never logged and never included in backups. The APK was scanned: no `AIza…` key pattern is present. |

**On the backend proxy:** the brief prefers one, but you also asked for no cloud backend or database. So the key stays on the phone in the encrypted vault, which is not in the APK or source. A proxy can be added later behind the same `LanguageModel` interface.

## 3. AI Provider screen

Open it from **Settings → AI & automation → AI provider**. Also reachable from the AI Agent centre.

It shows:
- an AI on/off switch, which requires a passed test;
- provider choice (Gemini, OpenAI, or Grok shown as planned) with the pricing notes;
- Gemini model selection;
- the key and **Test connection**;
- today's usage: requests against the limit, tokens reported by Google, failures, last success;
- the cost-guard settings;
- an error log of the last 30 errors, with type, time and message.

Screenshots are in this folder.

## 4. Test results

### Automated (JVM, `GeminiGatewayTest`, 21 tests, all passing; full suite 133/133)

These run against a local mock server that imitates Google's response format. They do not call Google.

| Scenario | Result |
|---|---|
| Request format: header key, no key in URL, JSON mode, 300-token cap, menu names without prices, single message | Pass |
| Long message truncated to 1,000 characters | Pass |
| English order ("I want 2 chicken thali") → ORDER_ITEMS, 2× Chicken Thali, tokens counted | Pass |
| Hindi menu question ("आज मेनू में क्या है?") → MENU_QUESTION, HI | Pass |
| Gujarati order ("મને એક ચિકન ગ્રેવી જોઈએ") → ORDER_ITEMS, GU, Chicken Gravy | Pass |
| Hinglish price question, code-fenced JSON accepted | Pass |
| Invented dish ("Butter Chicken") dropped; quantity 99 clamped to 50 | Pass |
| Quota exhausted (429, per-day quota) → AI paused, owner notified, next call refused without network, **OpenAI never called** | Pass |
| Per-minute 429 → cool-down only; works again after a minute | Pass |
| Invalid key (400 "API key not valid") → AI paused, owner notified | Pass |
| Network failure → reported once, no retry, AI not paused | Pass |
| Provider unavailable (503) → recorded, no retry | Pass |
| App daily limit and per-minute limit enforced before sending | Pass |
| Grok selected → refused, zero network calls | Pass |
| Unreadable model output → failure, never a guess | Pass |
| Connection tester: success only if the selected model is listed; invalid key and missing key reported honestly | Pass |
| Resume rules: verified OpenAI does not unlock Gemini; Grok can never be enabled | Pass |

### Live checks (real Google endpoint and emulator, 14 Dec 2026)

| Scenario | How | Result |
|---|---|---|
| Real endpoint and auth format | `curl` to `generateContent` and `models` with a deliberately invalid key | Google returned **HTTP 400 `API_KEY_INVALID`, "API key not valid"**. This confirms the header auth and the error format the gateway relies on. |
| Invalid key from the app | Saved a fake `AIza…` key and tapped **Test connection** | "Connection failed · Gemini rejected the request (400). API key not valid." (`03_gemini_invalid_key_real_test.png`) |
| Invalid key in a chat flow | AI test chat → Live AI → "mujhe 2 thali chahiye" | "Live AI failed: Gemini HTTP 400…"; logged as **Key rejected**; counted as a failure (`04_…`, `05_…`) |
| Owner notified | Same flow, with notification permission granted on the emulator | Notification "Google Gemini rejected the API key: AI replies are paused…" (`06_owner_notification_key_rejected.png`) |
| Network failure | Wi-Fi and mobile data off, Live AI message | "Live AI failed: Network error: Unable to resolve host…", one attempt, no crash (`07_network_failure.png`) |
| Clean-up | Fake key removed; notification permission revoked | Done |

### Not yet verified (needs your Gemini key)

These need a real, valid key. I did not ask you for one, per your earlier instruction.

| Scenario | Status |
|---|---|
| Successful Gemini connection test | **Pending your key** |
| Real Hindi, Gujarati and English answers from Gemini | **Pending your key.** Parsing of the exact response format is tested; the model's actual understanding is not. |
| A real quota-exhausted response from Google | Not triggered on purpose, since it would use up your quota. The logic is covered by tests that use Google's documented 429 format. |

**Steps once you have a key (about 5 minutes):**
1. Go to **Settings → AI provider → Google Gemini key and test**, paste the key, Save, then Test. It should show "Connected · model gemini-2.5-flash-lite is available".
2. Open **AI test chat → Live AI** and send:
   - `Hi, menu please`
   - `mujhe 2 chicken thali chahiye`
   - `આજે મેનુ શું છે?`
   - `मुझे एक चिकन ग्रेवी चाहिए`

   Check the "Understood: … · language" lines.
3. Check **AI provider → Usage today**: requests and tokens should go up.
