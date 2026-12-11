# Installation

## Requirements
- An Android phone running Android 8.0 or newer (Android 13+ recommended).
- WhatsApp Business (or WhatsApp) installed on the **same phone**, if you want message capture and the "Send via WhatsApp" handoff.
- About 60 MB of free space.

## Install the APK
1. Copy `deliverables/final/SapnasKitchenAiAgent-final-debug.apk` to the phone.
2. Open it. If Android asks, allow "Install unknown apps" for the file manager you used.
3. Tap **Install**.

**Updating from an earlier version:** install the new APK over the old one. Do **not** uninstall first, because uninstalling deletes all orders, customers and settings. The database upgrades itself without losing data. This was tested from Phase 1 → 2 → 3 → final.

## First-time setup (about 5 minutes)
1. Open the app. The **setup** screen appears.
2. Enter the business name, the **full business/pickup address** (you must type it; the app never guesses it), the business WhatsApp number (default +91 88660 21829) and, optionally, the kitchen operator's number.
3. Finish setup. The app starts with **Kitchen CLOSED, AI PAUSED, Porter automation OFF**.
4. Add your dishes under **More → Menu**.
5. When you are ready to take orders, tap **Open Kitchen** on the dashboard.

## Optional: WhatsApp message capture
1. **More → Settings → WhatsApp automation → Grant Notification Access** → allow *Sapna's Kitchen AI Agent*.
2. Switch on **Capture WhatsApp messages**.
3. Keep WhatsApp notifications **on, with message previews shown**. The app can only read what the notification shows.

## Optional: AI replies
1. Add and test the OpenAI key (see [API_SETUP.md](API_SETUP.md)).
2. Try it first in **More → AI test chat**.
3. Tap **Resume AI** on the dashboard. AI replies appear in each chat as **drafts**. Tap **Send via WhatsApp** to open WhatsApp with the text filled in, then press send there yourself.

## Recommended phone settings
- Allow notifications for the app, so you get alerts for handovers, READY problems and reboots.
- Exclude the app from battery optimisation (**Settings → Permissions** in the app has a shortcut). Otherwise Android may stop the notification reader.

## Release signing
The delivered APK is **debug-signed** because no release keystore was provided. To make a release build:
1. Create a keystore: `keytool -genkey -v -keystore sk-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias sk`.
2. Add a `signingConfigs { release { … } }` block to `app/build.gradle.kts` that reads the passwords from environment variables. Never commit them.
3. Run `gradlew assembleRelease`.

Note that a release-signed app cannot be installed over the debug app; Android requires the same signature. Switching means uninstalling, which deletes data. Take an encrypted backup first (**Settings → Backup & restore**) and restore it afterwards.

## Building from source
JDK 17 and Android SDK 35 are required. Then:
```
gradlew assembleDebug          # APK in app/build/outputs/apk/debug/
gradlew testDebugUnitTest      # unit tests
```
