# Device and live-account release checklist
Completed checks are marked below. Remaining items are unrun or partially covered as noted. Use clearly labeled test tasks and preserve existing user data.

## Capture and launcher
- [x] Samsung launcher: compact 1×1 widget; one tap starts capture.
- [x] Automatic speech end; preview has only text, progress, Discard/Retry/Save.
- [ ] Five seconds accepts once; repeatedly race Save with timeout.
- [x] Touch/focus/edit permanently stops timer and opens keyboard.
- [ ] Blank/partial/Retry/Discard/Back create no unwanted task.
- [ ] Rotate/background at 4.9 seconds; recover draft, never silently submit.
- [ ] Kill during preview; recover draft and explicitly Save.
- [ ] Repeated widget taps cannot start parallel captures.

## Recognition
- [ ] Record phone/Android/service/en-US model versions.
- [ ] Airplane mode with Wi-Fi off: dictate several tasks accurately.
- [ ] Missing model/engine: explain, allow manual entry or Retry, no remote fallback.
- [ ] System-default and selected service work.
- [ ] Inventory Android Whisper app's exported RecognitionService and test reuse if present.
- [ ] If native inadequate: evaluate whisper.cpp Android example, model license/hash/storage/RAM/battery/latency/accuracy; integrate with explicit setup.
- [ ] Verify no raw audio retained by Pico:VoiceTask.

## Durability and failures
- [x] Queue offline; kill/reboot/reopen; all tasks survive.
- [ ] Capture before midnight; reconnect tomorrow; retain original date.
- [ ] Change phone timezone after acceptance; retain frozen date.
- [ ] Crash after local commit before enqueue; startup/periodic recovery schedules.
- [ ] Kill before/after add; no blind re-add.
- [ ] Interrupt field updates; resume with stored IDs.
- [ ] Race workers/edit/delete; claimed records cannot change.
- [ ] Safe indefinite backoff/Retry-After under OS scheduling.
- [ ] Force-stop/battery limits documented; resume when OS allows.

## RTM and accounts
- [x] Personal API key; browser write authorization; Keystore round trip.
- [x] Literal title with tomorrow, #tag and !2; no Smart Add.
- [x] Actual RTM title/list/priority 1/date-only due verified.
- [ ] Different phone/account timezones and RTM default due settings.
- [ ] Revoke/expire token; retained blocked task; one attention notice.
- [ ] Reconnect another account; old pending tasks never cross accounts.
- [ ] Deleted/archived list; retained task and safe destination repair.
- [ ] Probe external_id return/filter and uniqueness; record sanitized evidence. Automatic reconciliation stays disabled until proven.
- [ ] Link uncertain task by known IDs; verify account/title/list/fields.
- [ ] Local uncertain deletion warns and never deletes remote task.
- [ ] Notification denial preserves outbox and red badge.
- [ ] Amber pending/red attention/no empty badge; one short success tone per batch.

## Build
- [x] Run connectedDebugAndroidTest on actual device.
- [x] Install/update APK with same key; backup excluded.
- [x] Record date, tester, versions and evidence in TEST_RESULTS.md.

## Completed follow-up checks
- [x] Seven Samsung UI/storage/task-isolation tests, including mint pill design.
- [x] Real native en-US dictation with airplane mode on and Wi-Fi off.
- [x] One captured task survived actual force-stop/restart and reached RTM with frozen date.
- [x] Three queued records survived full reboot and reached synced state; later remote changes by the user explain subsequent not-found readbacks.
- [x] 33 local tests, including a 35-second response pause and interrupted-download classification.
- [x] Full build, lint, signed APK and complete requirements preservation/cleanup.
- [x] Home-screen widget opens only the modern capture pill; confirmed by user.

Full battery-restriction stress, deliberate live token revocation/account switching, notification denial, and actual delayed transmission across a phone date/timezone change remain unrun. See TEST_RESULTS.md.

## 0.1.4 cow icon follow-up
- [x] On the actual Samsung launcher, compare the 52 dp cow widget with adjacent app icons; apply an 11 dp upward correction for label-space alignment.
- [ ] Confirm the adaptive cow app icon follows the launcher mask and themed-icon setting.
- [ ] Tap the widget: capture pill only. Tap the normal app icon: full settings/outbox.
- [x] Check pending/attention badge legibility on the compact widget; observed in the actual phone screenshot.
- Direct hold-to-open is unsupported by Android launcher APIs and is not implemented. No menu is substituted for the requested direct gesture.

## 0.1.5 recovery release checks
- [x] Full build/lint, 55 local regressions and signature verification.
- [x] Host SQLite v1-to-v2 schema/preservation/defaults/indexes/foreign keys and deletion cascade.
- [ ] Run OutboxRecoveryTest: five isolated-database Android checks.
- [ ] Install in place; verify original pending task/draft/credentials remain.
- [ ] Confirm pending cards precede collapsible Settings and expose Check RTM, Copy text and Delete locally.
- [ ] Verify the reported task can be checked without entering identifiers; do not resend/delete it without the user choosing that action.
- [ ] Live all-list/completed/archived lookup and explicit candidate linking.
- [ ] On disposable isolated fixture data, test Delete locally and badge/notification clearing during a slow network request.
- [ ] On an isolated/mock endpoint, exercise the acknowledgment-gated new-send flow and its fresh recheck.

## 0.1.6 foreground dispatch
- [x] 62 local regressions, full build/lint/instrumentation compilation and signature verification.
- [ ] On the actual phone, leave a captured task queued, open the app and verify Attempts advances without waiting for JobScheduler.
- [ ] Press Send now repeatedly; verify a single remote creation and live phase/status updates.
- [ ] Pause/rotate/reopen during a send; preserve the outbox and prevent parallel foreground/background sends.
- [ ] Test a network that Android has not validated but can reach RTM.
- [ ] Confirm offline/online reconnection and foreground retry deadlines.
- [ ] Keep on-device speech enabled and verify RTM sync still runs.
- [ ] Inspect WorkManager status on the reported phone to establish the exact reason the earlier job did not start.
