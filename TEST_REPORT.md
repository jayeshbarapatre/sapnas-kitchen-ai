# Test report

Only tests that were actually executed are listed. Date: 2026-12-11. Build: version 2.0.0 (versionCode 3).

## Unit tests (JVM): `gradlew testDebugUnitTest`
**112 tests, 0 failures, 0 skipped.** The raw JUnit XML is in `deliverables/final/evidence/unit-test-results/`.

| Suite | Tests | Covers |
|---|---|---|
| OrderEngineTest | 20 | 17-state transition whitelist, guards, ETA, duplicates, capacity, bookings, priority, edits |
| InboxTest | 14 | Capture switch, notification dedupe, full WhatsApp conversation → exactly one order after "haan", replies stay drafts, AI gates (paused / takeover / owner lock), owner reply → takeover, complaint escalation, model failure gives no reply, unknown-number contact never gets an order, READY parser, operator READY, non-operator READY ignored, ambiguous/unmatched READY changes nothing, commands disabled, operator by contact name |
| DomainRulesTest | 14 | Owner controls, setup rules, defaults |
| ValidatorsTest | 12 | Phone, text and secret validation |
| AgentTest | 11 | English conversation end-to-end, unavailable/unknown dishes, totals from the menu, low confidence/complaint escalation, early delivery request (no promise), language detection (EN/HI/GU/Hinglish), ETA wording, menu matcher, OpenAI adapter request/response over MockWebServer (schema, model, bearer header), OpenAI failures reported not faked, draft cancel |
| ConnectionTesterTest | 11 | OpenAI, Maps, WhatsApp and Porter testers over MockWebServer: success only on real success |
| Phase2RulesTest | 10 | Dashboard/owner control rules |
| UseCaseTest | 7 | Order creation, menu use cases |
| BackupCryptoTest | 6 | AES-GCM backup, wrong password, tampering |
| SecurityScanTest | 4 | No hardcoded keys, no secret/message logging, manifest (no backup, no cleartext, one exported activity, no SMS/contacts/accessibility), no unofficial WhatsApp or cloud-DB libraries |
| LocationTest | 2 | Map-link coordinate parsing; geocoding statuses (OK/approximate, ZERO_RESULTS, REQUEST_DENIED) |
| RecoveryTest | 1 | Reboot: AI paused, kitchen not opened, BOOKING_IN_PROGRESS → NEEDS_MANUAL_REVIEW, owner alerted |

## Instrumented tests (emulator `sk_test_api35`, Android 15, x86_64)
Run with `adb install -r` plus `am instrument`. `connectedAndroidTest` was **not** used, because it uninstalls the app and wipes data.

**6 tests, all passed:** `migration_1_to_2`, `migration_2_to_3`, `migration_3_to_4`, `full_chain_1_to_4_opens_with_room`, `dashboard_stats_are_calculated_from_room`, `empty_database_gives_zero_stats`. They were run against the final build.

## Manual emulator checks (same emulator)
| Check | Result |
|---|---|
| Upgrade install Phase 1 → 2 → 3 → 4 → final without uninstalling | Data kept (orders, bookings, customers, menu, chats). No crash |
| AI test chat, Hinglish order: "Hi" → "mujhe 2 thali chahiye" → name → address → "haan" | Summary showed ₹500 from the local menu. "Submitted" only after "haan". Nothing saved |
| Paste customer message while AI is paused | Stored. Message shown: "AI did not reply: AI is paused" |
| Owner reply | Stored as "Draft — not sent". Chat taken over, owner lock banner shown |
| Send via WhatsApp (WhatsApp not installed on the emulator) | wa.me opened in Chrome. State changed to "Opened in WhatsApp — sending not confirmed" |
| Resume AI | Takeover and lock cleared |
| WhatsApp automation settings | Capture refused until Notification Access is granted |
| Real `adb reboot` with Notification Access granted | Listener service started at boot. No crash. Kitchen state unchanged. AI stayed paused/not configured |
| Dashboard alerts sheet | Pending approval / manual review / notifications-off items shown |

Screenshots are in `deliverables/evidence/phase5`, `deliverables/evidence/phase6-10` and `deliverables/final/evidence`.

## Not tested (and why)
- **Real WhatsApp notifications:** WhatsApp cannot be installed or signed in on the emulator, and another app cannot post notifications as `com.whatsapp`. The parsing code (`WhatsAppNotificationListener.extract`) has **not** been run against real WhatsApp notifications. Verify on the real phone: send a message from a second phone and check that it appears in Chats.
- **Real OpenAI calls:** no API key was provided (as instructed). The adapter was tested only against a mock server.
- **Real Google Geocoding and Porter calls:** no keys were provided. Tested only against a mock server.
- **Fresh install on the emulator:** not repeated, to preserve the upgrade-test data. Defaults are covered by unit tests.
- **Release-signed build:** no signing credentials were provided.
