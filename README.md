# Sapna's Kitchen AI Agent

An Android app that helps Sapna's Kitchen take home-food orders on WhatsApp. It keeps the menu, orders, customers and delivery bookings on the phone. It can read incoming WhatsApp messages, draft replies with AI, and track each order from the first message to delivery.

**The owner stays in control.** The app never sends a WhatsApp message by itself. It never opens the kitchen, resumes the AI or books a rider on its own, including after a restart.

## What it does

| Area | What you get |
|---|---|
| Dashboard | Kitchen OPEN/CLOSED, AI ACTIVE/PAUSED, Porter status, today's orders and revenue, alerts |
| Orders | 17-step lifecycle from first message to delivery, timeline of every change, duplicate protection, priority requests |
| Menu | Dishes, prices, availability. Used dishes are archived, not deleted, so old orders stay correct |
| Customers | Profiles, saved drop addresses, order history |
| Chats | WhatsApp messages captured from notifications (opt-in), AI reply drafts, owner takeover, send lock, internal notes |
| AI agent | Understands English, Hindi, Hinglish and Gujarati. Takes an order step by step and asks the customer to confirm before anything is created |
| AI test chat | Try the agent offline without an API key. Nothing is sent and nothing is saved |
| Kitchen commands | The authorized operator sends `<customer phone> READY` on WhatsApp and the order is marked READY |
| Delivery | Drop-location check (paste a map link or look up the address), manual Porter booking with every attempt recorded |
| Safety | After a reboot the AI is paused and uncertain bookings go to manual review. Data is encrypted in backups and API keys are stored in the Android Keystore |

## Key rules built into the app

- Prices always come from the menu on the phone. The AI cannot change them.
- An order is confirmed only after the customer says yes to a summary.
- Delivery time is shown as an approximate estimate, about 180 minutes after confirmation, never a promise. Requests for earlier delivery are recorded as **PRIORITY_REQUESTED**.
- Defaults after setup: kitchen **CLOSED**, AI **PAUSED**, Porter automation **OFF**.
- No cloud database. Everything stays on the phone.

## Documents

| File | For |
|---|---|
| [INSTALLATION.md](INSTALLATION.md) | Installing the APK and first-time setup |
| [API_SETUP.md](API_SETUP.md) | Adding OpenAI, Google Maps, WhatsApp and Porter keys |
| [PERMISSIONS.md](PERMISSIONS.md) | Every permission and why it is needed |
| [KNOWN_LIMITATIONS.md](KNOWN_LIMITATIONS.md) | What the app does not do, and why |
| [ARCHITECTURE.md](ARCHITECTURE.md) | How the code is organised (developers) |
| [TEST_REPORT.md](TEST_REPORT.md) | Tests that were actually run and their results |
| [PROJECT_STATUS.md](PROJECT_STATUS.md) | Phase-by-phase status |
| [FINAL_COMPLETION_REPORT.md](FINAL_COMPLETION_REPORT.md) | Final delivery summary |

## APK

`deliverables/final/SapnasKitchenAiAgent-final-debug.apk` (version 2.0.0, debug-signed). A release-signed build needs your own signing key; see INSTALLATION.md.
