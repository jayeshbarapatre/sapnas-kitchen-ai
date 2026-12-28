# Architecture

Single-module Android app, package `com.sapnaskitchen.aiagent`.
- **Stack:** Kotlin 2.0, Jetpack Compose (Material 3), Hilt, Room 2.6, DataStore, WorkManager, OkHttp, kotlinx.serialization.
- **Build targets:** minSdk 26, targetSdk 35.
- **Backend:** none. No cloud database and no remote orchestration.

## Layers
```
features/*        Compose screens + ViewModels (one file per feature)
coreui/           Theme, shared components, status → colour mapping
domain/model      Plain Kotlin models (Order, OrderStatus, Conversation, OwnerSettings…)
domain/repository Interfaces
domain/usecase    Business rules: OrderLifecycle, OrderRules, CreateManualOrderUseCase, LocationRules, OwnerControlRules…
data/             Repository implementations (Room, DataStore), backup
database/         Room entities, DAOs, migrations (schemas exported to app/schemas)
ai/               AgentModels, AgentBrain (rules + 4-language templates), LanguageModel (Simulated + OpenAI)
automation/       InboxProcessor, AgentRunner, ChatActions, KitchenCommandParser, StartupRecovery, BootReceiver, health worker
integrations/     HTTP executor, connection testers, WhatsApp notification listener, Geocoding, ExternalApps (handoffs)
security/         Keystore-backed credential vault, backup crypto
```

## Order lifecycle
`OrderStatus` has 17 states with a whitelisted transition map. `OrderLifecycle.transition()` is the only writer of status, and it enforces these guards:
- `CONFIRMED` and `PENDING_OWNER_CONFIRMATION` require `customerConfirmedAt`.
- `BOOKED` requires a recorded booking.
- On confirmation it sets the timestamps and computes `estimatedDeliveryAt = confirmedAt + estimate`.
- Every change writes an `order_events` row and an audit entry.

```
NEW → COLLECTING_DETAILS → AWAITING_CONFIRMATION → (PENDING_OWNER_CONFIRMATION) → CONFIRMED → SENT_TO_KITCHEN → PREPARING → READY
READY → LOCATION_VALIDATION → AWAITING_BOOKING → (BOOKING_IN_PROGRESS) → BOOKED → PICKED_UP → DELIVERED
side exits: BOOKING_FAILED, NEEDS_MANUAL_REVIEW, CANCELLED
```

## Message → order pipeline
```
WhatsApp notification ──► WhatsAppNotificationListener.extract()  (WhatsApp packages only; no groups/summaries)
Owner "Customer said" ──┐
                        ▼
                InboxProcessor.process()
                  ├─ capture switch off → ignored
                  ├─ sender = authorized operator → KitchenCommandParser → READY (single exact match only) → automation_events
                  └─ customer → conversation (dedupe by SHA-256 of title|time|text) → AgentRunner
                                   gates: AI ACTIVE · chat AI on · no takeover · no send lock
                                   LanguageModel.understand()  → AiUnderstanding (JSON)
                                   AgentBrain.decide()        → session, reply text, effects
                                   effects: SubmitOrder (CreateManualOrderUseCase, idempotent requestKey) ·
                                            RecordPriorityRequest · Escalate (takeover + owner alert)
                                   reply stored as DRAFT → owner taps "Send via WhatsApp" (wa.me handoff)
```
**Design choice:** the LLM only *extracts* information. `AgentBrain` is pure Kotlin. It matches dishes against the local menu, computes totals, decides the next question and writes the reply from fixed templates in English, Hinglish, Hindi and Gujarati. A model mistake can therefore never invent a price, a dish or a delivery promise. If confidence is low, or the message is a complaint or an explicit request for a human, the chat goes to the owner.

## Concurrency and safety
- **Send lock:** the AI holds a 60-second lock while it drafts. The owner holds a 10-minute lock while writing. The AI never runs while the owner holds the lock, and the owner taking over stops the AI until it is explicitly resumed.
- **Duplicate protection:** a unique `messages.externalKey` for notifications, a unique `automation_events.dedupeKey` for commands, and a unique `orders.requestKey` for orders, plus a "same phone and items within 30 minutes" check.
- **StartupRecovery:**
  - On reboot, it pauses an ACTIVE AI.
  - On any start, it moves orders stuck in `BOOKING_IN_PROGRESS` to `NEEDS_MANUAL_REVIEW`.
  - It never opens the kitchen, resumes the AI or books delivery.

## Database (Room v4)
Tables:
- menu_items, customers, customer_addresses
- orders, order_items, delivery_bookings, order_events
- conversations, messages
- kitchen_events, automation_events, audit_log

Migrations `1→2`, `2→3` and `3→4` are all additive or copy-based (no destructive fallback). They are tested with `MigrationTestHelper` on a device.

## Settings and secrets
- `OwnerSettings` and `IntegrationConfig` are stored as JSON in DataStore and contain no secrets.
- Secrets are kept in `CredentialVault`, encrypted with AES-GCM using a Keystore key, and are never logged or backed up.

## Business manager layer (v3.0.0, Room v8)
- `database/entity/BusinessEntities.kt` + `dao/BusinessDao.kt`: `product_costs` (1:1 with `menu_items`, kept separate because menu sync rewrites menu rows), `product_cost_history`, `expenses`, `daily_closings`, `app_settings`, `backup_metadata`. Orders gained `discountPaise`, `paymentMethod`, `area`, `orderAt`; order items gained the per-item `unitCostPaise` snapshot. `MIGRATION_7_8` only adds tables and columns, then backfills `orderAt`.
- `domain/business/`: `BusinessModels` (6 business statuses mapped onto the 17 stored states; payment status and method; expense categories), `FinanceEngine` (pure Kotlin: P&L, trends, product performance, target, customer mix, closing figures), `WhatsAppOrderParser` (offline rules).
- `data/business/BusinessRepository`: transactional writes (orders + customer upsert by normalised phone + cost snapshots + payments), one shared `live` snapshot for all screens, settings, closings, backup log. `CsvExporter`, `AppLock` (PBKDF2 PIN hash, never backed up).
- Profit rules: revenue = item sales − discount, without delivery charges, counting only orders recognised as sales (from Confirmed by default; Delivered-only as an option). Gross = revenue − saved item costs. Net = gross − non-ingredient expenses. Ingredient expenses are not subtracted again unless "Actual purchases" mode is chosen.
- UI: `features/business/*` (Home, Orders, Order editor/detail, Customers, Products, Expenses, Reports, Daily closing, Data & backup, Settings/Lock, WhatsApp import, More hub). Previous automation screens remain reachable from More.
