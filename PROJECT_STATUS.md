# PROJECT_STATUS — Sapna's Kitchen AI Agent

Checkpoint file. On resume, read this first, then run `git log --oneline` and `git status`.

## Phase status
| Phase | Scope | Status |
|---|---|---|
| 1 | Android foundation, setup, settings, credential vault, connection testers | ✅ Done |
| 2 | Dashboard and owner controls, Room v2 | ✅ Done (PHASE2_COMPLETION_REPORT.md) |
| 3 | Database: customers and addresses, archival, events, bookings (Room v3); Customers UI | ✅ Done |
| 4 | Order engine, 17-state lifecycle | ✅ Done |
| 5 | AI engine: `LanguageModel` (OpenAI strict JSON + offline simulator), `AgentBrain` rules and 4-language templates, AI test chat | ✅ Done (no real OpenAI call made; no key) |
| 6 | WhatsApp notification capture (opt-in), manual "Customer said" entry, native handoff | ✅ Done (not run against real WhatsApp) |
| 7 | Gated AI drafts, takeover/resume, send lock, audit | ✅ Done |
| 8 | Operator "PHONE READY" / "ORDER READY" commands, manual READY fallback | ✅ Done |
| 9 | Location: map-link parser, Google geocoding (owner-checked), radius rules; Porter manual booking | ✅ Done (Porter API booking intentionally not implemented) |
| 10 | Boot/startup recovery: AI paused after reboot, uncertain bookings → review | ✅ Done (real reboot tested) |
| 11 | Security scan tests, permission review | ✅ Done |
| 12 | Dashboard chat alerts, chat list badges | ✅ Done |
| 13 | Final APK + docs | ✅ Done |
| 14 | **v3.0.0 Business manager** (Room v8): orders with payments/discounts, customers, products & cost history, expenses, finance engine, reports, daily closing, WhatsApp text import, encrypted backup v3 + CSV, app lock | ✅ Done (deliverables/final/business-manager-v3.0.0/FINAL_REPORT.md) |
| AI provider | Gemini free-tier integration, AI gateway, AI provider screen | ✅ Done (live answers pending the owner's key) |
| UI v2 | Complete UI/UX redesign ("Chili & Cream", Space Grotesk, custom icons, logo, new navigation, AI Agent centre) | ✅ Done (DESIGN_SYSTEM.md, deliverables/ui-gallery-v2) |

## Latest verified state (2026-12-14, v2.2.0-gemini)
- AI provider: **Google Gemini** (default `gemini-2.5-flash-lite`, free tier) through `AiGateway`. It has cost caps, pauses AI and notifies on quota or bad key, never retries, and never switches provider. OpenAI is optional; Grok is planned and cannot be selected.
- Unit tests **133/133** (21 new Gemini/gateway tests). Instrumented **6/6**.
- Live: the real Google endpoint returns 400 API_KEY_INVALID for a fake key; the in-app test, chat flow, owner notification and network failure were all checked on the emulator. Real Gemini answers are **pending the owner's key**.
- APK `deliverables/final/SapnasKitchenAiAgent-v2.2-gemini-debug.apk` (code 5). Report: `deliverables/ai-provider/AI_PROVIDER_REPORT.md`.
- Earlier APKs are kept unchanged.

## Verified state (2026-12-14, UI v2)
- Unit tests: **112/112 pass**. Instrumented tests: **6/6 pass**.
- APK `deliverables/final/SapnasKitchenAiAgent-v2.1-redesign-debug.apk`, v2.1.0-redesign (code 4), SHA-256 7723a99d…496d, debug-signed.
- Gallery: `deliverables/ui-gallery-v2` (light and dark, small screen, v1→v2 comparison). Reports: `deliverables/final/BUILD_AND_REGRESSION_REPORT_v2.1.md` and `deliverables/ui-gallery-v2/UI_REDESIGN_REPORT.md`.
- UI layer only. No changes to logic, schema, permissions or services.

## Previous verified state (2026-12-11)
- Unit tests: **112/112 pass**.
- Instrumented tests: **6/6 pass** on `sk_test_api35`.
- Final APK `deliverables/final/SapnasKitchenAiAgent-final-debug.apk`, v2.0.0 (code 3). Installed as an upgrade on the emulator and launched with no crash.
- The Phase 1 and Phase 2 APKs are unchanged.

## Database
Room **v4**. Migrations 1→2, 2→3 and 3→4 are all non-destructive (3→4 adds `conversations.agentState`).

## Git milestones
769a199 Phase 2 · c1c1f50 Phase 3/4 · 4124863 Phase 5 · aa89856 Phases 6–8, 10 · 7cc37d2 Phases 9, 11 · 21ad30d Phase 12 · efc9f66 Phase 13

## Open items for the owner
1. Test WhatsApp capture on the real phone: grant access, enable capture, and send a test message from another phone.
2. Add an OpenAI key, test it, and try it in the AI test chat before resuming the AI.
3. If a release build is wanted, provide a signing keystore (see INSTALLATION.md).
