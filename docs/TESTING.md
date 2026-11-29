# Testing and limitations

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
