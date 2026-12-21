# Sending and sync status (0.1.6)

## Immediate foreground sending
With Pico:VoiceTask open and an internet-capable network available, Send now invokes the in-process sender instead of waiting for Android to start a background job. Accepted captures also nudge this sender while the capture window is still visible. Foreground entry, network availability and foreground retry deadlines check the durable outbox again.

The sender uses the same Room claims, mutex and SyncEngine as background recovery. Repeated taps coalesce and cannot cause parallel creation of the same queued task. A request arriving as a send pass finishes triggers another pass. UNCERTAIN tasks remain excluded from automatic creation.

## Durable backup
WorkManager remains the restart/reboot/background safety net. Immediate requests use APPEND_OR_REPLACE so they are not discarded by an unfinished job. Android 12+ backup jobs request expedited execution, falling back to ordinary jobs when quota is unavailable; older Android versions retain ordinary background work. No active network request is canceled just to replace a job. Background timing remains subject to Android restrictions. Foreground sending and retry timers do not depend on JobScheduler starting the backup.

## What the screen means
The status line reports current operations: checking the account, preparing sync, checking the destination, sending, setting priority/due date and verifying. It also reports waiting for connectivity, waiting for another RTM operation, a safe retry time or a scheduling problem.
Attempts counts actual SyncEngine starts. Zero means no engine attempt has started yet; scheduling a job is not a send attempt. The old version's Send now could display scheduled while nothing had started. The exact scheduler/constraint reason for the user's old stalled job has not been read from the phone.

## Speech setting
On-device speech recognition controls only how speech becomes text. It does not disable RTM networking or enable a general offline mode. It can stay enabled while tasks synchronize. This release changes its label and explanation, not the recognition engine.

## Verification
62 local tests pass, including immediate foreground dispatch without a background scheduler, finishing-pass handoff, repeated presses, offline/online transition, failed-pass recovery, no duplicate creation and phase reporting. Build/lint/instrumentation compilation and APK signature pass. Actual phone/JobScheduler/foreground lifecycle testing is pending because USB is unavailable. Install over the existing app to retain queued tasks; do not uninstall or clear storage.

References: [unique work policies](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/manage-work), [expedited work](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work).
