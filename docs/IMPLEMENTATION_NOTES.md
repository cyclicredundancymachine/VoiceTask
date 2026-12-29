# Implementation notes
Kotlin/native views; Room transactional outbox and recoverable drafts; WorkManager unique synchronization and periodic/startup/reboot recovery; AppWidgetProvider.
Capture has a separate task affinity and floating pill dialog. Final speech results alone enter preview. Editing/backgrounding cancels auto-save; UUID insertion and a transition gate prevent competing Save/timer submissions.
The VoiceRecognizer interface supports system-default and dedicated on-device recognition. Native en-US was tested; Whisper remains replaceable/conditional. No raw audio is saved.
RTM uses HTTPS, write authorization and required sorted-parameter signatures. Tokens, API key and shared secret are encrypted using an Android Keystore AES-GCM key. Backup and device transfer exclude local data.
ADDING is persisted before create; an unknown dispatched outcome becomes UNCERTAIN. CREATED stores opaque remote IDs before priority/date updates. Updates are resumable and readback verifies all required fields. external_id is not treated as an idempotency guarantee.
HTTP request bodies are single-use with an atomic write guard. Connection-route recovery is allowed only before transmission; body replays and redirects are forbidden. Safe retry intervals target 30s, 1m, 2m, 5m, then 15m, subject to OS limits and Retry-After.
Recent-change reads reduce verification traffic; identity always uses stored list/series/task IDs. A full-list fallback handles older records and clock errors.
Slow networks are tolerated with 45s connection/write, 90s read-idle and 240s call limits. Local acceptance remains immediate. Download failures are distinguished from invalid JSON.

## Cow icon and launcher gestures
Version 0.1.4 replaces the app icon with the user-selected Neon cow artwork: a 512px WebP (about 21 KB) in a proportionally inset adaptive foreground, navy background and API 33+ monochrome vector. The widget uses the same adaptive drawable at a fixed 52 dp instead of stretching across its cell; the existing pending/attention badge remains. No dependencies or capture/synchronization changes are introduced.
Home-screen long press is handled by the launcher, not AppWidgetProvider or the app activity. The requested direct hold-to-open cannot be implemented through standard app/widget APIs. The proposed static menu action was removed after the user clarified the requirement; the original SettingsActivity launcher entry remains.
References: [Android adaptive icons](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive), [launcher shortcuts](https://developer.android.com/develop/ui/compose/system/shortcuts/creating-shortcuts), [widget gesture limits](https://developer.android.com/develop/ui/views/appwidgets/overview#gestures).

The widget graphic is raised by 11 dp within its launcher cell to compensate for the label space beneath neighboring app icons, based on the actual Samsung home-screen comparison. The root cell remains the touch target and badge/layout move together.

## Recovery reliability (0.1.5)
See RECOVERY.md and RECOVERY_PLAN.md. The outbox precedes collapsible settings; recovery no longer asks for RTM IDs. User-selected matches are revalidated. Explicit recreation requires a fresh empty lookup and duplicate-risk acknowledgment, with a transactional recovery event. Schema 2 adds verificationMisses (default 0) and cascading recovery_events. Missing stored IDs retry five times before review; no new add occurs. Attention/credential-error handling uses narrow SQL updates, and widget refreshes serialize authoritative DB reads. Local deletion never waits on the network mutex. Historical generic errors cannot reveal the lost transport cause.

## Foreground send correction (0.1.6)
Application activity/network callbacks nudge a process-local ForegroundPump while visible. A supervisor IO scope drains eligible durable rows without waiting for JobScheduler. OutboxSync serializes foreground and background passes with the existing mutex/claims. Pump nudges coalesce without a finishing-pass lost wakeup. Foreground retry timers are independent of WorkManager setup. Persistent requests append-or-replace instead of KEEP, with API 31+ expedited quota fallback; no cancellation/replacement of active sends. Settings shows SyncEngine phases and meaningful wait reasons. The speech-only setting is renamed to avoid implying that RTM networking is disabled.

## Pico:Memory (development)
Memory capture and downstream organization are separate from the RTM state machine. See [Pico:Memory architecture](PICO_MEMORY.md) for immutable source captures, stable fact IDs, typed relationships, canonical person profiles, review and filing recovery. Do not embed real memory data or operational credentials in source or public docs.
