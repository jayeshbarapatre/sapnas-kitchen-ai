# Known limitations

These are deliberate, or are caused by what official APIs allow.

## WhatsApp
1. **The app never sends messages itself.** AI and owner replies are drafts. **Send via WhatsApp** opens the chat with the text filled in, and you press send. The app cannot know whether you sent it, so it shows "Opened in WhatsApp — sending not confirmed".
2. **Capture depends on notifications.** If notifications are muted, previews are hidden, the chat is open on screen, or Android stops the reader, messages are missed. Use **Customer said** in the chat to paste them in.
3. **Saved contacts show a name, not a number.** A chat from a saved contact has no phone number, so the AI will not create an order there and hands the chat to you. Unsaved customers work fully.
4. **Not tested against real WhatsApp notifications.** This could not be done on the emulator; see TEST_REPORT.md. Test on the real phone before relying on it.
5. Group chats, voice notes, images and location pins are not read. A location pin shows up only as the notification's text.
6. The Cloud API fields can be tested but are not used for sending.

## AI
7. The AI needs a key for the selected provider (Gemini by default), a successful test, and the owner to tap **Resume AI**. After a reboot it is paused again.
7a. Live Gemini answers in Hindi, Gujarati and English have **not** been tested against Google, because no real key was provided. Request format, parsing, quota, invalid-key and network handling are covered by unit tests, and invalid-key and network failures were also checked live on the emulator.
7b. The app cannot tell whether billing is enabled on your Google project. Keep billing off to stay on the free tier. Free-tier prompts may be used by Google to improve its products.
8. The offline simulator uses simple keyword rules. It is for trying the flow and is not as good as the real model.
9. There is no conversation memory beyond the current order (dishes, name, address, stage). Long or unusual conversations are handed to you.
10. Delivery charges are not calculated. The summary says charges "will be confirmed by us".

## Kitchen READY command
11. The operator is recognised by the notification title: their number, or the contact name entered in settings. Anyone saved in your phone under that exact name would also be treated as the operator, so give the operator a unique contact name.
12. If a phone number matches more than one order in the kitchen, nothing changes and you are alerted. Use the order number instead (for example "SK-0012 READY").

## Delivery and Porter
13. **Porter booking is manual.** The partner API's booking and payment flow could not be verified, so the app never books, cancels or pays for a rider. You book in the Porter app and record the CRN.
14. Distance checks use straight-line distance, not road distance. Without coordinates, the service-radius check is skipped and you are told so.
15. Google Geocoding results can be approximate. The app says so, and you must confirm with the customer.

## General
16. The final APK is **debug-signed**. Moving to a release-signed build later means uninstalling, so take an encrypted backup first.
17. Data lives on one phone. Use **Backup & restore** to keep a copy. Backups do not include API keys, so re-enter them after a restore.
18. Delivery estimates are approximate (default 180 minutes after confirmation) and are never promised.

## Business manager (v3.0.0)
- **Cloud code is still in the app.** The earlier cloud-backend sync (`BackendSyncEngine`) and the Firebase Messaging library were kept, because removing features needs the owner's approval. They do nothing unless paired or configured, but on a phone that is already paired, the sync still runs. It also pushes and pulls menu items, which then show up as products without a cost.
- **Orders from before v3 have no saved cost.** Their profit is overstated, and the app flags this. The **Apply** button on the notice in Products & costing fills them in only when the owner asks.
- **WhatsApp import is rule-based.** It handles common English/Hinglish/Gujarati-transliterated messages and the WhatsApp export format. Unusual wording can be missed. Nothing is saved until the owner reviews and saves the order.
- **Fingerprint/face unlock** needs Android 9+ and an enrolled biometric. It was not tested with a real fingerprint (the emulator had none enrolled). The PIN always works.
- **Forgotten PIN:** the only way back in is clearing the app's data, which deletes everything. Keep backups.
- **Debug-signed APK, tested on an emulator only.** It was not run on a physical phone.
