# Testing and limitations

## Current: 0.1.8 — December 21, 2026
The Pico:VoiceTask rename passed full offline build, lint, all 65 JVM tests and instrumentation compilation (1m47s). APK metadata/signature and in-place Samsung installation were verified. The exact on-screen name, unchanged task/draft records and existing RTM authorization were independently checked. One opt-in read-only device test passed (1.2s); it created or changed no tasks. The earlier date repair and other historical device results below remain separate evidence.

## Historical: 0.1.7 — December 17, 2026
Version 0.1.7 / code 8 fixes date-only RTM submission west of UTC: the frozen date is encoded as midnight in the verified RTM account timezone and sent as explicit UTC with parse=0 and has_due_time=0. Titles remain literal and verification remains strict. Build/lint/65 JVM tests and instrumentation compilation passed on December 17, 2026. Same-signer in-place installation and live existing-task date readback passed on Samsung, including preservation of reviewed remote edits and completion status. Broad foreground lifecycle/JobScheduler stress and other previously listed unrun scenarios remain unverified.

The explicit-opt-in PendingReadbackTest inspectPendingRemoteFields is read-only. Its separate reconcileReviewedDates method writes only under pendingRepair=true with an exact reviewed snapshot plan, rechecks identity/account/fields/completion, never calls add/delete, and records local recovery audit entries. Keep real plans and diagnostics private under .tooling. Normal connected tests skip both diagnostics without their flags.

## Version 0.1.6
- Full build, lint, all 62 JVM tests and instrumentation APK compilation passed. Final full run: 1m 19s. V2 APK signature verified.
- 26 state/verification tests, 16 HTTP transport tests, 14 recovery tests and 6 foreground-pump tests; zero failures, errors or skips. Coverage includes ambiguous creates, explicit rejection, delayed readback, original dates, account isolation, failed/malformed searches, user-selected remote-ID validation, deletion during lookup and repeated approvals.
- The 35-second network-pause test remains part of the suite.
- Independent host SQLite validation passes using the actual migration SQL and generated Room schemas: v1 task/draft preservation, v2 defaults/columns/indexes/foreign keys and audit deletion cascade. Run Python tools/Verify-Migration.py.
- Five new Android tests compile for migration, local deletion, stale/claimed records, recovery audit atomicity and stale notification handling. They are UNRUN: no phone is connected, and the existing SDK has no emulator. Live recovery search and the changed outbox UI also remain unverified on device.

## Earlier device verification
Seven Samsung Android 17 capture/UI/storage/task-isolation tests passed on the earlier pill implementation. Actual airplane-mode en-US dictation, force-stop/restart, full reboot persistence, live RTM literal title/list/priority/date readback, and the widget's separate pill launch were tested. Version 0.1.4's selected Neon cow, 52 dp size and 11 dp upward alignment were installed and visually checked on the actual Samsung dock. These are historical results, not new 0.1.5 device tests.

## Limits
The reported historical create failure cannot be reconstructed because the earlier app discarded its underlying transport reason. An unconfirmed send is not proof of absence in RTM. Exact-title matches are only candidates until user confirmation; external_id is not treated as an idempotency guarantee. A user-approved resend can still create a duplicate and requires explicit acknowledgment; automatic ambiguous-create replay remains prohibited.
Long battery-restriction stress; actual delayed transmission across a changed phone date/timezone; live token revocation/account switching/notification denial remain unrun. Native recognition is unchanged; Moonshine/Whisper are not integrated and no AI review is performed.

LiveRtmTest stays explicitly opt-in. Normal test runs do not silently create remote tasks. Do not run capture fixtures against real data without the explicit offline guard.

## Immediate-send coverage
Foreground dispatch is tested independently of a background scheduler, including finishing-pass requests, repeated nudges, offline-to-online transition, recovery after a failed drain, no duplicate remote creation and actual phase reporting. The foreground and background paths share claims and engine serialization. Phone lifecycle/network callbacks and the exact cause of the earlier delayed WorkManager job remain unverified. See SCHEDULING.md.

## Pico:Memory development verification
For the separate memory workflow, use the acceptance and privacy checklist in [Pico:Memory architecture](PICO_MEMORY.md). The released VoiceTask test evidence above does not certify an unreleased memory build or the next scheduled filing run. Use synthetic fixtures and distinguish build, device, cloud delivery, filing and retrieval verification.
