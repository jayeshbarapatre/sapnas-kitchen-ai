# Sapna's Kitchen Business Manager v3.0.0: final report

**APK:** `deliverables/final/business-manager-v3.0.0/SapnasKitchen-BusinessManager-v3.0.0-debug.apk`
Package `com.sapnaskitchen.aiagent`, versionCode 7, versionName `3.0.0-business`, debug-signed.
SHA-256 `11434666036bfecf64493f6c5fcfaf608a2b4a1bd72b34bcc688f4a6c446a7f4`

It installs over v2.3.0 as an in-place upgrade. Existing data is migrated (Room v7 → v8), not wiped.

## 1. What was reused
- The whole app shell: Kotlin, Compose, Hilt, Room, DataStore, theme (Chili & Cream, Space Grotesk), icons, and type-safe navigation.
- Existing tables are used as they are: `customers` (one profile per normalised +91 number), `orders`, `order_items`, `payment_records` (payments and refunds), `menu_items` (products), `audit_log`.
- The encrypted backup engine (AES-256-GCM, PBKDF2), extended to backup format 3 with every business table.
- The phone validation, order numbering and order events that already existed.
- Every earlier automation screen (operations board, WhatsApp inbox, kitchen, Porter, menu, AI agent, notifications, settings) is still in the app. They are reachable under **More → Previous automation features**.

## 2. What was redesigned
- **Navigation:** the app now opens straight to the business Home. The bottom bar is Home / Orders / Customers / Reports / More.
- **Order model:** the 17 stored states are shown as 6 business statuses (Received, Confirmed, Preparing, Ready, Delivered, Cancelled). Orders gained discount, payment method, area, order date/time and a per-item **cost snapshot**.
- **Payment status** is derived from recorded payments: Paid, Partially paid, Pending or Refunded.
- **Backup:** the file is decrypted and its contents shown before anything is replaced. Newer-version files are refused. The app lock PIN is never included in backups.

## 3. What is new
| Module | Where |
|---|---|
| Dashboard: today / month figures, monthly target (150 by default; remaining, needed per day, projected, last month), 14-day chart, alerts | Home |
| Order entry and editing: multiple products, editable price, discount, delivery charge, UPI/Cash/Other, paid/partial/pending, back-dated orders | New order / Order detail |
| Payments: part payments, refunds (no more than received), "mark fully paid" | Order detail |
| Customers: profile, stats, favourites, notes, purchase history, no duplicates | Customers |
| Products & costing: Chicken Dry and Chicken Curry at ₹420 (cost ₹210 / ₹220), component breakdown, packaging presets (container ₹7.50 + bags), cost history | More → Products & costing |
| Expenses: 9 categories, optional link to an order; ingredient categories are not double-counted | More → Expenses |
| Financial analytics and reports: P&L with definitions, daily/weekly/monthly trends, product profit, new vs repeat customers, retention, Sunday vs weekday, cancellation rate, target history, date filter, CSV export | Reports |
| Daily closing: day report, notes, history, "changed since closing" when late entries arrive | Home → Close day |
| WhatsApp import: Share from WhatsApp or paste; offline extraction with "Sure / Check / Guess" per field; never saved automatically | Home → WhatsApp |
| Data & backup: encrypted backup and restore through the file picker, CSV (orders, customers, expenses, P&L), backup history, data-loss warning | More → Data & backup |
| Optional PIN lock with biometric unlock (relocks after 1 min in the background) | More → Business settings |

The database moved from v7 to v8: 6 new tables and 5 new columns, all added without dropping anything. The full schema is in `app/schemas/.../8.json` and the migration is `SkDatabase.MIGRATION_7_8`. No new libraries were added: charts are drawn with Compose, and biometrics use the Android framework API.

## 4. Tests passed (on the final build)
- **Unit tests: 195/195 pass** (164 existing + 31 new). The new ones cover financial rules, discounts, double-counting, cost snapshots, payments, refunds, target maths, retention, CSV escaping, PIN hashing and the WhatsApp parser. Results are in `test-results/unit/`.
- **Instrumented tests on the emulator (Android 15): 15/15 pass.** Output is in `test-results/instrumented/`.
  - The v7→v8 migration keeps every row and backfills the new columns, and the full 1→8 chain validates.
  - Acceptance scenarios 1, 2, 3, 4, 6, 7, 8, 10, 11 and 12 run against the real repository and SQLite.
  - An older test (`full_chain_1_to_4_opens_with_room`) was already failing because it only registered migrations up to v5. It now registers the full chain.
- **Upgrade on a real install:** v2.3.0 with existing data was upgraded on the emulator. No pre-existing row was lost in any table. Details are in `test-results/upgrade-v2.3.0-to-v3.0.0-row-check.txt`.
- **Checked by hand in the UI** (screenshots in `screenshots/`):
  - new customer order, paid by UPI (scenario 1);
  - WhatsApp Share → extract → review → save (scenario 5);
  - partial payment (scenario 4);
  - **airplane mode**: expense added and net profit recalculated (scenarios 8 and 9);
  - Reports totals checked by hand;
  - day closed;
  - backup file written through the file picker, then restore preview checked;
  - PIN lock: wrong PIN rejected, correct PIN unlocks.
- **Bug found and fixed during testing:** opening Business settings with the lock on crashed, because the `USE_BIOMETRIC` permission was missing.

## 5. Limitations (honest list)
1. **Cloud code still present (needs your decision).** The brief says no cloud backend and no Firebase. The earlier cloud-backend sync and the Firebase Messaging library are still in the app, because removing existing features needs your approval. They are idle unless configured, but **the test emulator was already paired**. On it the sync pulled 26 conversations and 2 menu items (Chicken Kalegi ₹350, Chicken Tikka ₹150) during testing. If your phone is paired, the same happens there. Say the word and I will remove the sync, the Firebase dependency and the INTERNET-based automation.
2. **The old order (SK-261216-001, ₹120) has no cost saved,** so its profit counts as 100% until you tap **Apply** on the "no cost" notice in Products & costing. The app shows a warning for it.
3. **Debug-signed APK, tested on an emulator only.** No physical phone was connected. Biometric unlock could not be tested with a real fingerprint.
4. **The WhatsApp import is rule-based.** It is tested on common formats, but unusual messages may need manual fixes. Low-confidence fields are flagged.
5. Restoring a backup also applies the older automation-safety rule: kitchen closed, AI paused, Porter off, API keys re-entered.

## 6. Where things are
- APK, this report, screenshots and test results: `deliverables/final/business-manager-v3.0.0/`
- Code: `app/src/main/java/com/sapnaskitchen/aiagent/{domain/business, data/business, features/business}`, plus the database files listed above.
- Docs updated: `ARCHITECTURE.md`, `PROJECT_STATUS.md`, `KNOWN_LIMITATIONS.md`.
- Nothing has been committed to git.
