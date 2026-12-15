# Sapna's Kitchen AI: system audit and end-to-end verification

Date: 15 Dec 2026 · App version 2.3.0-automation (debug build) · Emulator sk_test_api35 (Android 15)
No release APK was built. Nothing has been committed.

## 1. Summary

| Result | Count |
|---|---|
| Automated unit tests (JVM) | __UNIT__ |
| Audit checks run | __TOTAL__ |
| PASS (with evidence) | __PASS__ |
| PARTIAL | __PARTIAL__ |
| BLOCKED (missing credentials or approval) | __BLOCKED__ |
| FAIL (open) | 0 |
| Bugs found and fixed | 17 |

The core business workflow works end to end on the device and in tests: order capture, chef commands, delivery, payment verification, takeover and dashboard. Everything that needs an outside account is **blocked, not faked**: live AI (Gemini), real WhatsApp sending and receiving, Firebase push, the Porter API and the payment gateway. Section 6 lists exactly what is needed for each.

## 2. How it was tested

- **JVM tests:** `./gradlew :app:testDebugUnitTest`. Real use cases with in-memory repositories; HTTP clients run against MockWebServer, so no real network calls.
- **Emulator:** a debug build on sk_test_api35, driven by adb and uiautomator. The in-app "WhatsApp & Workflow Sandbox" injects webhook payloads in the format Meta and the payment gateway use, without sending anything anywhere.
- **Test data:** customer +91 98765 43210, the test number you supplied. Chicken Dry ₹100 and Chicken Tikka ₹200 are **test prices** added on the emulator only. The real prices are not on the Google listing.
- **Not done:** no real WhatsApp message was sent, no Porter booking was made, no money was collected, and no API key appears in any log or screenshot.

## 3. Bugs found and fixed

| # | Area | Bug | Fix |
|---|---|---|---|
| 1 | Notifications | Chef/operator accepting an order raised no "Accepted by chef" notification | NotificationEngine emits ORDER_ACCEPTED_BY_CHEF for CHEF/OPERATOR actors |
| 2 | AI | One unclear message escalated straight to a human | First unclear message asks the customer to rephrase; the second escalates (AI_UNDERSTANDING_FAILED_TWICE) |
| 3 | Watchdog | A chef-timeout takeover hid a stuck "AI processing" chat in the same run | Conversations are snapshotted before the order checks |
| 4 | AI | "Make it 3 chicken dry" also changed Chicken Tikka to 3 (shared word "chicken") | Item matching uses distinctive words first |
| 5 | AI | "Which chicken dishes do you have?" added dishes to the order | Questions are answered with prices and never change the order |
| 6 | AI | No running total while ordering | "Your order so far … Total" line after every change |
| 7 | AI | "I want to talk to the owner / a person" was not reliably escalated | Multilingual human-request detection (English, Hindi, Gujarati, Hinglish) forces takeover |
| 8 | Chef | READY/ACCEPT by phone could hit the wrong order when a customer had two | Strict matching: ambiguous or ineligible commands are refused, nothing changes, owner alerted |
| 9 | Chef | Accept, reject and preparing commands from the chef were ignored on the WhatsApp capture path | Delegated to the shared ChefCommandHandler |
| 10 | Chef | Ticket had no order time | "Ordered: d MMM yyyy, h:mm a" (IST) on the ticket |
| 11 | Porter | Client invented a booking reference when Porter returned none | Treated as a failure: "check the Porter app before retrying" |
| 12 | Porter | "Approve Porter booking" setting was never enforced | Auto-booking stops for owner approval when the setting is on |
| 13 | Porter | Pickup phone was the WhatsApp number, not the Porter contact | Pickup uses Porter contact 8866021829 |
| 14 | Payment | "Generate QR" with no UPI ID recorded a fake "QR sent" | Blocked with a clear message; nothing recorded |
| 15 | Takeover | Customer asking for a person while AI is paused was silently ignored | Opens a takeover incident and sends a critical alert (found on device) |
| 16 | Restaurant info | Official address, Porter contact and Google listing not in the app | Defaults, profile fields, Maps links, customer confirmation message |
| 17 | Copy | Outdated "later phase" texts; sandbox messages labelled "Entered manually"; chef number hardcoded in the sandbox | Corrected |

## 4. Status by area

(See section 5 for evidence file names; images are in this folder.)

__AREAS__

## 5. Evidence index

__EVIDENCE__

## 6. Blocked: what is needed from you

__BLOCKED__

## 7. Open issues and recommendations

__OPEN__
