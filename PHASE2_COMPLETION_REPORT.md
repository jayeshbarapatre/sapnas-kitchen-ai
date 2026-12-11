# Phase 2 Completion Report — Dashboard & Owner Controls

Development build. There is no production app or live business data; the "Phase 1 installation" used below is the
development emulator install created during Phase 1 testing.

## APK
| Item | Value |
|---|---|
| File | `deliverables/phase2/SapnasKitchenAiAgent-phase2-debug.apk` |
| Package | `com.sapnaskitchen.aiagent` |
| Version | `1.1.0-phase2` (versionCode 2) |
| Build date | 2026-12-11 19:49 (IST, build machine) |
| Size | 19,427,314 bytes (≈18.5 MiB) |
| SHA-256 | `c1f976b9cbe74710de60cd24ff18312ce763518fb4a9fe039a111a0b292ad624` |
| Signing | Android debug key (not for Play Store) |

Phase 1 APK `deliverables/phase1/SapnasKitchenAiAgent-phase1-debug.apk` is unchanged (SHA-256 `111c6920…dc6c`).

## Implemented features
- Dashboard header: SK logo placeholder, app name, live date/time, connectivity chip (Online / No internet / Offline from
  `ConnectivityManager`), notification bell with attention count, settings shortcut.
- Kitchen card: OPEN / CLOSED / NEEDS OWNER SETUP; Open/Close each behind a confirmation dialog.
- Closed-kitchen rule: orders created while not OPEN are stored as *Awaiting approval*, flagged `receivedWhileClosed`
  and `needsManualReview`. Nothing is rejected. Reopening the kitchen does not change any order.
- AI card: AI ACTIVE / AI PAUSED / NOT CONFIGURED; Pause All AI; Resume only when OpenAI and WhatsApp are verified.
- Per-conversation "AI for this chat" switch (stored in Room); the global pause overrides it and the screen says so.
- Porter card: Automation OFF/ON switch (blocked until a real Porter connection test passes), Manual Booking,
  Integration Available / Not Configured.
- Integration health cards: Connected, Configured, Not Configured, Disconnected (network failure), Error (rejected),
  Permission Required (WhatsApp notification access).
- Today's statistics from one Room query: enquiries, orders, pending approval, confirmed, preparing, ready, Porter
  bookings, delivered, manual review, and delivered revenue, plus an empty state.
- 8 quick actions; bottom navigation Home / Orders / Chats / Kitchen / More.
- Manual-review toggle on order detail; "Manual review" filter on Orders.
- Room schema v2 with non-destructive `MIGRATION_1_2`.

## Automated test results
- **JVM unit tests: 60 run, 60 passed, 0 failed.** The suites are Validators (12), DomainRules (14), BackupCrypto (6),
  ConnectionTester (11, MockWebServer), UseCase (7) and Phase2Rules (10).
  XML results: `deliverables/phase2/evidence/unit-test-results/`.
- **Instrumented tests on the emulator (API 35): 3 run, 3 passed.**
  - `migration_1_to_2_keeps_phase1_data_and_adds_defaults`: real `MigrationTestHelper` using the exported v1 schema.
  - `dashboard_stats_are_calculated_from_room`: all nine stats plus revenue.
  - `empty_database_gives_zero_stats`.
- One existing test failed after the Phase 2 rule change. `manual order below threshold is confirmed` assumed a
  non-open kitchen would auto-confirm. The test now opens the kitchen first, which is the correct Phase 2 behaviour.

The Phase 2 tests cover: the closed-kitchen order rule; reopening the kitchen not confirming pending orders; the global
AI pause overriding per-chat switches; the AI display states; first-install defaults; network failure → Disconnected
vs. rejection → Error; and Porter automation being blocked until verified.

## Emulator upgrade test (Phase 1 → Phase 2)
Emulator: AVD `sk_test_api35` (Android 15, x86_64). The Phase 1 install was **not** uninstalled and its data was **not** cleared.

| Check | Result |
|---|---|
| Phase 1 data before upgrade | DB `user_version` 1; menu: Gujarati Thali ₹250; order SK-261211-001 (Asha Patel, ₹500, CONFIRMED) |
| `adb install -r` upgrade | Success; `firstInstallTime` unchanged (19:28:06) → same install, data kept |
| Migration | `user_version` 2; new columns present; order, items and menu unchanged; new flags default 0 |
| Business profile | Name, address, WhatsApp +91 88660 21829 and pickup coordinates all retained |
| Settings | Kitchen OPEN (owner's Phase 1 choice) retained; AI not active; Porter automation OFF |
| Dashboard | All cards render; no crash (0 `FATAL EXCEPTION` in logcat) |
| Close kitchen | Confirmation dialog → CLOSED |
| Order while closed | SK-261211-002 → Awaiting approval, "Received while the kitchen was closed" banner, manual review on |
| Reopen kitchen | Confirmation dialog states pending orders are not confirmed; SK-261211-002 stayed Awaiting approval |
| Stats vs DB | Orders 2, Pending 1, Confirmed 1, Manual review 1, others 0 — matched DB |
| Lifecycle → delivered | SK-261211-001 Preparing → Ready → manual booking recorded → Picked up → Delivered |
| Stats after delivery | Porter bookings 1, Delivered 1, revenue ₹500 — matched DB |
| Per-chat AI switch | Thread created; switched OFF; stored `aiEnabled = 0`; global-pause notice shown |
| Porter ON guard | Blocked: "Porter must pass a connection test." |
| AI resume | Blocked: shows NOT CONFIGURED + Configure (no keys entered) |
| Force-stop + relaunch | Kitchen, pending order, delivered order, chat switch, Porter OFF all persisted |
| Second upgrade (versionCode 2) | Installed over the tested data, launched, no crash |

Database snapshots, taken before the upgrade, after it, and after the tests:
`deliverables/phase2/evidence/*.db*`.

Screenshots: `deliverables/phase2/evidence/screenshots/p2_01 … p2_19`.

## Bugs found and fixed during Phase 2 testing
1. Dashboard header had a doubled status-bar gap. Removed the duplicate `statusBarsPadding` (screenshot p2_19).
2. Order detail said "Promised within 3 hours", which reads as a guarantee. It now says "Estimated delivery (approx.)".
3. The version label was still `1.0.0-phase1`. Bumped to `1.1.0-phase2` / versionCode 2.

## Known issues and limitations
- WhatsApp message reading or sending and AI replies are **not implemented** in Phase 2.
- Porter connection test endpoint (`/v1/get_quote`) is **not verified** against a real Porter business account.
- No API keys were entered, so no "Connected" state was exercised on device. Connected is only ever shown after a real
  successful test (unit-tested with MockWebServer).
- The bottom-nav label is "Chats" rather than "Conversations", so the label isn't truncated with five items.
- The Phase 1 APK still contains the top-bar inset bug that was fixed during Phase 1 testing.
- Test artefact: the manual Porter booking reference on SK-261211-001 reads `TEST-CRN-1wTest Rider`. The adb typing
  helper put both values into one field. This is a harness issue, not an app defect.
- Material icon `ReceiptLong` deprecation warnings (cosmetic).

## Tests not performed
- Real OpenAI / Maps / WhatsApp / Porter connection tests: no credentials, and no paid keys required during development.
- Notification-access permission grant flow on a device with WhatsApp installed: WhatsApp is not on the emulator.
- Physical-device testing.
