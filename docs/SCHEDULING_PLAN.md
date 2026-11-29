# Immediate-send correction (0.1.6)

## Report and evidence
The user sees QUEUED, Attempts: 0 after repeatedly pressing Send now. This proves no SyncEngine attempt has started; the screenshot does not identify Android's exact scheduler/constraint reason. Code inspection confirms Send now only enqueued WorkManager work with KEEP, which can ignore subsequent requests and lose a capture at worker handoff. Offline-only speech recognition is unrelated to RTM networking.

## Change
- Start an in-process sender while an activity is visible, after capture, on foreground entry, on network availability and on Send now. It does not wait for JobScheduler or require Android's internet validation probe.
- Keep durable WorkManager recovery as backup. Use APPEND_OR_REPLACE instead of discarding new nudges; expedite immediate backup work on Android 12+ with quota fallback. Do not cancel an active network request to replace it.
- Both paths share OutboxSync, its mutex, atomic Room claims and the same SyncEngine. UNCERTAIN tasks are never automatically recreated.
- Coalesce foreground nudges without losing a request arriving at completion; maintain foreground retry timers independently of background scheduling.
- Show live sync phases, connectivity wait, active-operation wait and retry time. Do not present scheduling as proof of a started send.
- Relabel the speech setting On-device speech recognition and explain that RTM still uses the internet.

## Verification
Add tests for immediate dispatch without a background scheduler, finishing-worker handoff, repeated button presses, offline-to-online recovery, failure recovery, no duplicate creation and phase reporting. Run existing state/HTTP/recovery tests, compile instrumented tests and lint. Device diagnosis/installation remains pending unless the phone is connected; always announce device work in CAPS.

## Result
Implementation and 62 local tests, final build/lint/instrumentation compilation, package/version and signature verification passed. The actual phone was unavailable; exact old JobScheduler state and new foreground lifecycle/network/UI behavior remain unverified on device.
