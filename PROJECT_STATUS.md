# PROJECT_STATUS — Sapna's Kitchen AI Agent

This is the checkpoint file. On resume, read it first, then run `git log --oneline` and `git status`.

## Phase status
| Phase | Scope | Status |
|---|---|---|
| 1 | Android foundation, setup, settings, credential vault, testers | ✅ Done (emulator-tested) |
| 2 | Dashboard and owner controls, Room v2 | ✅ Done — see PHASE2_COMPLETION_REPORT.md |
| 3 | Complete database: customers and addresses, archival, events, bookings | ✅ Core done (Room v3 + migration + tests). Customers UI: in progress |
| 4 | Order engine with the 17-state lifecycle | ✅ Domain and UI done, tests pass |
| 5 | AI conversation engine (OpenAI adapter + offline simulation) | ⏳ Next |
| 6 | WhatsApp notification capture + handoff | ⏳ |
| 7 | Conversation monitor, takeover, send lock | ⏳ (DB fields exist) |
| 8 | Kitchen READY command | ⏳ |
| 9 | Location and Porter (manual bookings and attempts done; Maps distance adapter pending) | 🟡 |
| 10 | Offline and recovery (boot receiver, retries) | ⏳ |
| 11 | Security and complete testing | ⏳ |
| 12 | UI polish | ⏳ |
| 13 | Final APK and docs | ⏳ |

## Latest verified state
- Unit tests: 80/80 pass (`gradlew testDebugUnitTest`).
- Instrumented tests (emulator `sk_test_api35`): 5/5 pass. They cover migrations 1→2, 2→3 and the 1→3 chain, plus the dashboard stats.
- The real emulator install upgraded v2→v3 with no data loss. Both orders, the booking and the menu item were kept, and the app launched without a crash.

## Database
- Room schema **v3** (`app/schemas/.../3.json`). Migrations: `MIGRATION_1_2` and `MIGRATION_2_3`; neither is destructive.
- New tables: `customer_addresses`, `delivery_bookings` (replaces `deliveries`), `order_events`, `kitchen_events`, `automation_events`.

## Key decisions
- Status names migrated: `PENDING_APPROVAL` → `PENDING_OWNER_CONFIRMATION`, `OUT_FOR_DELIVERY` → `PICKED_UP`.
- Rows migrated from v1/v2 that were already confirmed or later get `confirmedAt = createdAt`. This is an approximation, documented in the migration.
- Orders are priced only from the local menu. The request's own prices are ignored.
- `CONFIRMED` requires `customerConfirmedAt`. The ETA is `confirmedAt` + 180 min.
- Duplicate guards: a unique `requestKey`, plus "same phone + same items within 30 min" needs explicit owner override.
- Bookings: one row per attempt. The pickup and drop are snapshotted from settings and from *this* order only.
- The ETA wording is always "estimated / approx.". A priority request is a request only.

## Exact next task
Customers screens (list, detail, addresses), then Phase 5: the AI engine in `ai/` with an LLM adapter interface, an OpenAI adapter and an offline simulator.
