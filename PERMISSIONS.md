# Permissions

The app asks only for what it uses. Everything except the notification reader works without special permissions.

| Permission | Why | When asked | If refused |
|---|---|---|---|
| `INTERNET` | OpenAI, Google Maps, WhatsApp and Porter connection tests and AI calls | Granted automatically | — |
| `ACCESS_NETWORK_STATE` | Shows Online/Offline on the dashboard | Granted automatically | — |
| `POST_NOTIFICATIONS` (Android 13+) | Alerts: a customer needs you, READY problems, the AI could not reply, the app restarted, integration failures | When you allow notifications | No alerts. Check the dashboard bell instead |
| `ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION` | Optional: set the pickup coordinates from where the phone is in the kitchen | Only when you tap "Use current location" | Type the coordinates instead |
| `RECEIVE_BOOT_COMPLETED` | After a reboot: **pause the AI** and send uncertain bookings to review. It never opens the kitchen or resumes the AI | Granted automatically | — |
| **Notification Access** (special access, `BIND_NOTIFICATION_LISTENER_SERVICE`) | Reads incoming WhatsApp and WhatsApp Business notifications for one-to-one chats | Only when you tap **Grant Notification Access** | No message capture. You can paste customer messages into a chat yourself |

## What the notification reader does and does not do
- It reads only notifications from `com.whatsapp` and `com.whatsapp.w4b`, and only when **Capture WhatsApp messages** is on in the app. Granting Android access alone is not enough.
- It ignores groups, summary notifications ("5 new messages") and your own messages.
- It stores the text on the phone only. It never uploads chats, except that the AI sends the single message being read to OpenAI when the AI is ACTIVE.
- It never presses reply, never uses notification reply actions, and never sends anything.
- Message text is never written to system logs.

## Not requested
SMS, contacts, call log, phone calls, microphone, camera, storage, and accessibility services. A test (`SecurityScanTest`) fails the build if any of these are added to the manifest.

## Data
- The database is in the app's private storage. Android backup is **disabled** (`allowBackup=false`), so data is not copied to Google Drive.
- API keys are encrypted with an Android Keystore key and are never exported.
- Your own backups (**Settings → Backup & restore**) are password-encrypted with AES-GCM and a PBKDF2-derived key. Restoring one always leaves the kitchen CLOSED, the AI PAUSED and Porter OFF.
- The operator's phone number is shown in the app only as "ending ####". It is never shown to customers or sent to the AI.
