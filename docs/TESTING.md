# Testing and limitations
## Passed
- Version 0.1.4 builds, lints and produces a signature-verified debug APK.
- 33 JVM tests: state transitions, account isolation, frozen dates, no blank capture, Save/timer exclusion, network interruption, auth failure, malformed data, rate limits, partial updates, route recovery, no request-body replay, recent-read fallback and a 35-second paused response.
- Seven Samsung Android 17 UI/Room/task-isolation tests on the preceding pill implementation: preview countdown, editing, Back, rotation/background recovery, durable acceptance, atomic claims/account binding and separate floating capture task.
- Real native en-US dictation in airplane mode with Wi-Fi off.
- Captured task preserved through force-stop/restart and delivered with its original date.
- Three offline records survived a complete phone reboot and reached synced state. Later user changes to remote test tasks explain follow-up not-found responses.
- Live RTM literal title, Inbox, priority 1 and date-only due value verified. Safe recovery resumed against remote IDs after interrupted/unreadable responses.
- User accepted the mint pill design and confirmed the widget no longer brings Settings forward.

## Unrun or limited
Long battery-restriction stress; actual delayed transmission across a changed phone date/timezone; live token revocation/account switching/notification denial/manual uncertain resolution. Relevant failure policies have mock coverage. One speech sample does not establish general dictation accuracy.
RTM external_id retrieval was not demonstrated to be reliable/unique, so ambiguous creates require manual review.
LiveRtmTest is explicitly opt-in. It can create labeled test tasks only with explicit runner arguments; normal test runs do not silently create remote tasks. Do not run capture fixtures against real data unless the explicit offline guard is satisfied.

## 0.1.4 icon update
The user selected Neon option 1. The exact selected artwork is deployed as a 512px WebP, with Android adaptive icon masks and a 52 dp widget. The graphic was inspected under rounded-square/circular masks and at home size. Build/lint and all 33 local tests passed; no capture/sync code changed. In-place Samsung installation and actual dock comparison passed; an 11 dp upward offset aligns the graphic with adjacent app icons. The pending/attention badge remains readable. Direct hold-to-open remains unsupported; no substitute launcher menu is installed.
