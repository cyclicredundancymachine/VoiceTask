# Pico:VoiceTask installation

The app is named **Pico:VoiceTask** starting with 0.1.8 (code 9). Update over the existing app with `adb install -r`; the package ID and original signing key remain unchanged. See [branding](BRANDING.md).

## Installation and configuration
1. Build with JDK 17/21 and SDK 36 using README commands, or use the supplied debug APK after build verification.
2. Connect Android 8+ with USB debugging authorized. Run adb install -r app/build/outputs/apk/debug/app-debug.apk. Alternatively transfer the APK and allow installation from that file source. This is development-signed.
3. Open Pico:VoiceTask, then expand Settings. Enter a personal API key and shared secret obtained from https://www.rememberthemilk.com/services/api/keys.rtm. They are encrypted using Android Keystore AES-GCM. Pico:VoiceTask never collects your RTM password.
4. Tap Connect / reconnect RTM. Authorize write access in the browser, return, then tap Finish browser authorization. The desktop-style frob flow needs no callback domain/backend.
5. Configure your RTM account timezone in RTM. Blank/invalid timezone blocks verification. Choose a normal destination list; Inbox is resolved by API position.
6. Grant microphone permission. Attention notifications are optional; denial preserves failures in the outbox.
7. Install an English (US) offline speech model using phone speech-service settings. Keep Offline-only enabled for on-device speech and test airplane mode.
8. Add Pico:VoiceTask from the launcher's widget picker. Tap once, speak, wait five seconds to accept automatically. Touch text to cancel countdown and edit; then Save is required. Back/Discard cancel; Retry starts over.
9. If speech is unavailable, type in the same preview and Save. Interrupted previews reopen as drafts requiring Save.
10. Inspect attention cards at the top of the outbox. Use Check RTM to choose an existing match, Copy text or Delete locally. Unassigned captures require explicit account assignment. See RECOVERY.md for the guarded Send again workflow; no internal RTM identifiers need to be entered.

## Updating
Install with -r and the same signing key to retain data. Do not uninstall/clear storage as an upgrade procedure. Personal release signing is not configured.
Credentials are entered on-device for a personal application; distributing an embedded shared secret is insecure.

Instrumentation UI tests require an isolated Pico:VoiceTask installation with no account, pending tasks or draft. They skip when existing user data is present; do not clear real data to force them to run.

## Home-screen icons (0.1.4)
The cow widget is a fixed 52 dp graphic centered in one launcher cell; tap it to capture. The normal Pico:VoiceTask app icon uses Android adaptive-icon sizing and opens the full application. Keep that icon nearby for settings/outbox access. Existing widgets update in place after installing with `-r`; if the launcher caches the old artwork, remove and re-add the widget.
Long-press gestures on both widgets and normal icons belong to the launcher. Pico:VoiceTask cannot make holding either home-screen item directly open another activity. No custom long-press menu was added.

## Version 0.1.5 upgrade
Install in place with the same signing key. Room migrates schema 1 to 2 without clearing tasks or drafts. Host migration verification passed; Android migration tests are provided separately. Keep pending task data until device validation completes.

## Version 0.1.6 sending
Install over the existing app. Opening Pico:VoiceTask attempts eligible queued tasks directly while connected, and Send now nudges that foreground sender. Watch the sync-status line for actual progress or the reason for waiting. On-device speech recognition can remain enabled: it does not disable RTM networking. Version 0.1.6 uses the same Room schema 2 introduced in 0.1.5.

## Pico:Memory development
Memory capture and its private storage/filing workflow are documented separately in [Pico:Memory architecture](PICO_MEMORY.md). Do not treat these VoiceTask release installation instructions as verification that a memory build is installed or released. Preserve existing VoiceTask data and signing identity during any subsequent upgrade.
