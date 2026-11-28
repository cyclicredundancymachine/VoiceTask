# Implementation notes
Kotlin/native views; Room transactional outbox and recoverable drafts; WorkManager unique synchronization and periodic/startup/reboot recovery; AppWidgetProvider.
Capture has a separate task affinity and floating pill dialog. Final speech results alone enter preview. Editing/backgrounding cancels auto-save; UUID insertion and a transition gate prevent competing Save/timer submissions.
The VoiceRecognizer interface supports system-default and dedicated on-device recognition. Native en-US was tested; Whisper remains replaceable/conditional. No raw audio is saved.
RTM uses HTTPS, write authorization and required sorted-parameter signatures. Tokens, API key and shared secret are encrypted using an Android Keystore AES-GCM key. Backup and device transfer exclude local data.
ADDING is persisted before create; an unknown dispatched outcome becomes UNCERTAIN. CREATED stores opaque remote IDs before priority/date updates. Updates are resumable and readback verifies all required fields. external_id is not treated as an idempotency guarantee.
HTTP request bodies are single-use with an atomic write guard. Connection-route recovery is allowed only before transmission; body replays and redirects are forbidden. Safe retry intervals target 30s, 1m, 2m, 5m, then 15m, subject to OS limits and Retry-After.
Recent-change reads reduce verification traffic; identity always uses stored list/series/task IDs. A full-list fallback handles older records and clock errors.
Slow networks are tolerated with 45s connection/write, 90s read-idle and 240s call limits. Local acceptance remains immediate. Download failures are distinguished from invalid JSON.
