# Voice Task

Android widget for Remember The Milk

Implementation handoff  |  Requirements baseline  |  28 November 2026

## 01 / Product goal

Capture a spoken task from the Android home screen with one tap. Automatically create a Remember The Milk (RTM) task with priority 1 and a date-only due date of today. The user should never need to open RTM or manage routine synchronization.

### Approved capture experience

Place a compact 1 × 1 microphone widget on the home screen. Tap once to start listening; detect the end of speech automatically. A standard Android widget cannot reliably implement hold-to-talk because the launcher owns long-press gestures.

After recognition, show a small editable dialog for five seconds. Display only the text, countdown/progress bar, and three text-only buttons: Discard, Retry, Save. No title, priority or date labels, or redundant icons.

No interaction: auto-save once at five seconds. Touch/focus/edit the text: cancel the countdown for this capture, open the keyboard and require Save. Save immediately commits; Discard/Back cancels; Retry replaces the current draft and starts a fresh listening session.

Do not submit blank text, partial recognition, or an abandoned/backgrounded preview. Preserve a recoverable draft on rotation or interruption; never silently submit it. Disable duplicate submissions from racing timer/button events.

### Scope and defaults

Personal Android app; English (US) initially; RTM Inbox by default with a configurable normal list. Use the phone-local calendar date at confirmed capture (Save or auto-save), freeze it for all retries, and set priority 1. No recurring AI subscription, backend, or generative rewriting is required.

### Delivery baseline

Greenfield project. Create the Android application from scratch in the user-selected project folder. No existing source archive, repository, APK or prior implementation is required. Everything below is a release requirement, not a claim of completed work.

## 02 / Speech & offline architecture

### Recognition strategy

Keep a pluggable recognizer interface. Start with Android SpeechRecognizer and verify an installed on-device engine/model in airplane mode. Offer system-default and offline-only choices. Never silently send audio to a remote service when offline-only is selected.

If the existing Whisper app exposes a compatible recognition service, test direct reuse. Otherwise, if Android offline recognition is missing or inadequate, integrate a suitable on-device Whisper engine (e.g., whisper.cpp) with explicit model setup, licensing, storage and performance checks. Do not require a cloud AI key.

If no offline engine is ready, retain any recoverable draft, explain the problem, and offer manual text entry or Retry. Manual entry is a proposed fallback, not a previously approved UI requirement. Avoid keeping raw audio by default.

### Durable outbox

Commit an accepted task locally before acknowledging it or making any network call. Prefer a transactional Room/SQLite store or equivalent durable design. Each record includes UUID, title, local capture date/time and zone, frozen due date, priority, destination list and account ID, state, attempt count, retry time, sanitized error, remote IDs and per-step completion markers.

| State | Meaning / next action |
| --- | --- |
| QUEUED | Durable local task; wait for network or attempt safe creation. |
| ADDING / UNCERTAIN | Persist before calling add. A lost response or crash may mean a remote task exists. Reconcile first; never blindly add again. |
| CREATED | Persist RTM list, taskseries and task IDs; resume priority/due updates against those IDs. |
| BLOCKED | Authentication, invalid list or other permanent issue. Preserve and notify; resume when corrected. |
| SYNCED | All remote fields verified; remove from pending count. Retain only minimal receipt if needed. |

### Recovery guarantees

Use unique work plus atomic state claims; prevent overlapping workers, duplicate taps and edit/delete races. On startup, reboot or periodic recovery, reconcile durable records with scheduled work, including a crash between local commit and enqueue. Force-stop and OS battery limits can delay work until Android permits execution.

## 03 / RTM integration & sync policy

### Account and API

Use the official RTM API over HTTPS with a personal API key and shared secret, browser authorization for write access, and an encrypted token stored using Android Keystore. Never log credentials or signed URLs. Verify account identity on reconnect and never deliver one account’s pending tasks to another.

Use rtm.timelines.create; rtm.tasks.add with parse=0 for literal dictated text, explicit destination (resolve Inbox where needed) and the stable UUID as external_id. Persist returned opaque list_id, taskseries_id and task_id before any subsequent update.

Use rtm.tasks.setPriority (1) and rtm.tasks.setDueDate (date-only, no due time). Verify date format, timezone and actual stored value against official docs and a live test account. Do not reinterpret the title with Smart Add. Verify all required fields before marking synced.

An external_id is not a documented idempotency guarantee. Test whether the API can retrieve it reliably and uniquely. For ambiguous adds, reconcile only with a trustworthy match; if unavailable or inconclusive, flag for manual review. Never infer identity solely from title or timestamp.

### Retry and notification policy

Attempt promptly when connected; target backoff of 30 seconds, 1 minute, 2 minutes, 5 minutes, then 15 minutes between safe transient retries. Honor server rate limits and OS scheduling; these are approximate, not guaranteed intervals. Continue indefinitely for safe transient errors, not for ambiguous creates or permanent errors. Distinguish network failures before dispatch from uncertain post-dispatch failures; treat unknown outcomes conservatively.

Show a brief “Saved offline” or “Saved locally” acknowledgment, never “Task saved” as a remote success until verified. Play a short tone on successful RTM sync; aggregate reconnect sync feedback. Notify once when intervention is required, with a route to the outbox. Keep failures even if notification permission is denied.

### Widget and outbox

Badge the microphone widget only when pending items exist: amber count for ordinary pending tasks; red if any need attention. Settings outbox shows title, original due date, state/error, and safe actions: edit/delete unsent tasks, retry safe failures, reconnect, and resolve uncertain entries. Warn before deleting a local record when a remote task may exist; never delete remote tasks implicitly.

## 04 / Build, verification & release

### Proposed implementation baseline

Use native Android with Kotlin, Gradle Kotlin DSL, AndroidX, Room, WorkManager, and AppWidgetProvider. Choose compatible stable SDK and dependency versions based on installed tooling; proposed minimum SDK 26. Include a Gradle wrapper. Use a small modular architecture with separate capture, recognition, outbox, synchronization, API and settings components.

No implementation or device tests are assumed. Verify launcher behavior, RTM authentication and ambiguous-create reconciliation against current documentation. A working offline recognizer is required for offline voice capture; do not claim readiness until airplane-mode testing passes. Record dependencies, design decisions and any unverified behavior.

### Release acceptance tests

| Test | Required result |
| --- | --- |
| Capture / UI | One tap; 5-second preview; editing pauses; Save/timeout exactly once; Discard/Retry/Back/blank create no unwanted tasks; rotation/background safe. |
| Offline / recovery | Airplane-mode dictation with installed local model; several tasks survive kill/reboot; reconnect delivers once with original dates, including midnight/timezone changes. |
| Network / RTM | Simulate offline, DNS, timeout before/after add, malformed response, rate limits, partial update, crash after local commit and after remote add; no blind duplicate or lost task. |
| Account / outbox | Expired token, wrong account, deleted list, manual retry/edit/delete, badge counts and denied notifications behave safely. |
| Real device | Test on Samsung Android launcher; verify actual RTM title, list, priority 1 and due date; document any unrun tests. |

### Codex deliverables

Buildable source with wrapper, debug APK, unit/instrumentation tests (mock RTM transport), updated README, implementation notes, test results and remaining blockers. Run build/lint/tests; do not fabricate live or device test results. No secrets in repo or logs.

### Technical references

RTM API: https://www.rememberthemilk.com/services/api/methods.rtm

RTM key: https://www.rememberthemilk.com/services/api/keys.rtm

Android speech: https://developer.android.com/reference/android/speech/SpeechRecognizer

Android work: https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work

