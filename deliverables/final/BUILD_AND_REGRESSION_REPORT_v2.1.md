# Build and Functional Regression Report: v2.1.0-redesign

Date: 2026-12-14

## Build

| Item | Value |
|---|---|
| APK | `deliverables/final/SapnasKitchenAiAgent-v2.1-redesign-debug.apk` |
| Size | 20347788 bytes |
| SHA-256 | `7723a99d3753637e6093c1d696704daeb4b55b46ad299b8ecb554b900cf0496d` |
| Package / version | `com.sapnaskitchen.aiagent`, versionName 2.1.0-redesign, versionCode 4 (verified with aapt2) |
| Signing | Debug certificate (CN=Android Debug), verified with apksigner. No release keystore was available. |
| Previous APK | `SapnasKitchenAiAgent-final-debug.apk` (v2.0.0, code 3) is kept unchanged |
| Toolchain | AGP 8.7.3, Kotlin 2.0.21, Compose BOM 2024.12.01, minSdk 26, targetSdk 35 |
| Upgrade path | Install over v2.0.0 with `adb install -r`. Data is preserved because Room stays at v4 with no migration changes. |

## Automated tests

| Suite | Result |
|---|---|
| JVM unit tests (`:app:testDebugUnitTest`) | **112 / 112 passed**, 0 failures, 0 errors. Includes SecurityScanTest: no hardcoded keys, at most 2 Log calls, manifest rules. |
| Instrumented tests (emulator API 35, `am instrument`) | **6 / 6 passed** (`OK (6 tests)`) |

## Functional regression check (emulator, real app)

| Area | Check | Result |
|---|---|---|
| Launch | System splash shows the new drumstick mark, then the Dashboard | Pass |
| Bottom navigation | Home / Inbox / Orders / Delivery / Settings each open and restore state | Pass |
| Dashboard | Kitchen hero, status strip, KPIs, pipeline, 7-day chart, recent orders, AI and Porter controls, health, quick actions, alerts sheet | Pass |
| Kitchen controls | Open and Close Kitchen still require confirmation. The disabled state matches the current status. | Pass |
| AI Agent centre (new) | Reads existing data. Pause and Resume use the existing `OwnerControlUseCase` rules. | Pass |
| Inbox | Lists threads and opens the chat detail | Pass |
| Orders | Search, filters, card, then order detail | Pass |
| Delivery (Porter) | Now a top-level tab. Booking flow and config link are unchanged. | Pass |
| Settings hub | Kitchen board, Menu, Customers, Analytics, AI tools, theme, all settings, About | Pass |
| Kitchen board | Reachable from the hub and Dashboard, with a back button | Pass |
| Menu, Customers, Analytics | Open with real data | Pass |
| Settings sub-screens | Business profile, API config, WhatsApp automation, Permissions, Activity log, Backup, About | Pass |
| Theme | Light (`uimode night no`) and dark (`uimode night yes`) on all 28 captured screens | Pass |
| Small screen | 720×1280 at 320 dpi: Dashboard and navigation lay out correctly, long text ellipsises | Pass |

## What did not change

- No changes to WhatsApp capture, Porter, AI automation, order workflow, repositories, use cases, the database schema, API contracts, permissions, services or the manifest.
- The changes are in the UI layer only: theme, components, icons, navigation and screen composables. Two read-only ViewModel flows were added to the Dashboard (recent orders and 7-day counts), plus a new read-only `AiAgentViewModel`.
- No sample or fake data was added to production. Screenshots use the emulator's existing local test data.
