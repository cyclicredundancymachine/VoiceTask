# Requirements tracking
Implemented means source exists, with verification pending. No item is release-certified solely by source review. Complete original wording is in REQUIREMENTS.md.

| ID | Requirement | Implementation | Verification / status |
|---|---|---|---|
| CAP-01 | 1×1 one-tap widget, end-of-speech | MicWidget, AndroidRecognizer | Passed: Samsung widget opens capture; modern pill accepted by the user |
| CAP-02 | Minimal five-second preview, only Discard/Retry/Save | CaptureActivity | Passed: 7 current Samsung UI/storage/task tests; pill design accepted |
| CAP-03 | Touch/focus/edit stops timer, explicit Save | CaptureActivity, PreviewGate | Unit and Samsung editing/keyboard workflow passed |
| CAP-04 | Exactly once; no blank/partial/background submission | PreviewGate, UUID primary key | Unit/Samsung UI safety tests and real native capture passed |
| CAP-05 | Back/discard/Retry; rotation/interruption recovery | Room drafts, serialized writes | Samsung background/rotation/Back and real force-stop recovery passed |
| CAP-06 | en-US, priority 1, frozen phone date/time/zone | Task.capture | Unit tests passed |
| REC-01 | Replaceable system/offline-only recognition | VoiceRecognizer, AndroidRecognizer | Passed: real en-US dictation with airplane mode on/Wi-Fi off |
| REC-02 | Existing Whisper recognition-service reuse | Service picker; whisper.cpp evaluated | Samsung inventory: two Google services; no compatible Whisper service listed |
| REC-03 | Whisper integration if native inadequate; explicit model/license/performance | DECISIONS, DEVICE_TESTING | Native offline engine passed target-device evaluation; embedded Whisper remains conditional |
| REC-04 | Manual fallback, no raw audio retention | Same preview | the user approved fallback |
| OUT-01 | Transactional acceptance before acknowledgment/network | Room accept | Instrumentation passed on Samsung Android 17 |
| OUT-02 | All required outbox fields and step markers | Task entity | Implemented |
| OUT-03 | Atomic claims, unique work, edit/delete races | OutboxDao, Scheduling mutex | Instrumentation passed on Samsung Android 17 |
| OUT-04 | Startup/reboot/periodic recovery, enqueue gap | VoiceApp, Receiver, SyncWorker | Full reboot preserved three records; all reached synced |
| API-01 | Signed HTTPS official API, personal key, browser write auth | RtmClient | HTTP mocks and live browser authentication/RTM tests passed |
| API-02 | Keystore token encryption; no secrets in logs/repo | Vault, no backup/logging | Live authorization and token persistence across reboot passed |
| API-03 | Account verification and isolation | checkToken, bound tasks, explicit assignment | Unit tests passed |
| API-04 | Timeline, literal add parse=0, explicit list, external_id | RtmClient | Live literal title/Inbox/priority/date readback passed |
| API-05 | Remote IDs persisted before updates | CREATED transition | Unit test passed |
| API-06 | Priority 1/date-only due and readback verification | Step markers, remote comparison | Unit and live date-only/timezone readback passed |
| API-07 | No blind uncertain add, trustworthy reconciliation only | UNCERTAIN, explicit remote-ID link | External-id retrieval unproven; automatic reconciliation disabled |
| SYN-01 | Prompt network work, safe indefinite 30s/1m/2m/5m/15m retry | RetryPolicy, wake worker | Unit tests passed; OS approximate |
| SYN-02 | Rate limits and dispatch uncertainty | EventListener, Retry-After | HTTP mock tests passed |
| SYN-03 | Saved locally; verified aggregated sync tone | CaptureActivity, SyncWorker | Device pending |
| SYN-04 | Once-only intervention notice; denied permission retains records | attentionNotified | Device pending |
| UI-01 | Amber/red pending count, no empty badge | MicWidget | Samsung widget launch and capture-task isolation passed |
| UI-02 | Outbox title/date/state/error and safe controls | SettingsActivity | Device pending |
| UI-03 | Warn before local deletion if remote may exist | Local-only delete | Implemented; no remote-delete API |
| BLD-01 | Kotlin DSL, SDK≥26, AndroidX, Room, WorkManager, wrapper | Gradle project | Build and lint passed; wrapper included |
| TST-01 | Network, interruption, process, auth, account and foreground dispatch | Unit/mock/Room/pump tests | 65 local tests pass (December 21); date repair/readback verified on Samsung; historical device results retained; other new live/device tests pending |
| REL-01 | Source, APK, lint/tests, docs and honest blockers | README, docs, outputs | 0.1.8 built and installed in place; branding and existing authorization verified; date readback verified previously; broader foreground lifecycle/JobScheduler verification pending |
| CLN-01 | Verify full requirements; source Trash; delete temporary Word files | Verification and cleanup report | Complete: requirements preserved; Drive Trash independently verified; temporary Word files removed |

## 0.1.4 approved follow-up
| ID | Requirement | Implementation | Verification / status |
|---|---|---|---|
| ICON-01 | Cow artwork, normal icon size | Selected Neon artwork; adaptive app icon; 52 dp widget | Selected option 1 installed; 52 dp size and 11 dp upward alignment verified on the actual Samsung dock |
| HOLD-01 | Hold directly opens full app, no menu | No app/widget API can override launcher hold | Platform limitation; not implemented, no substitute menu shipped |

## 0.1.5 recovery follow-up
| ID | Requirement | Implementation | Verification |
|---|---|---|---|
| RECOVERY-01 | No opaque-ID entry; readable RTM lookup and confirmed match | TaskRecovery, filtered all-list/status/archived search | Unit/HTTP mocks pass; live lookup pending |
| RECOVERY-02 | Explicit immediate local-only deletion with feedback | Transactional deleteReviewed, network-independent UI path | Host deletion cascade passes; Android tests compiled, unrun |
| RECOVERY-03 | No blind recreation; informed one-time resend after successful recheck | Account/snapshot checks, acknowledgment, atomic audit and queue | Unit race/account/search/approval tests pass |
| RECOVERY-04 | Preserve useful failure cause; retry delayed readback safely | Body-dispatch boundary, strict rejection parsing, stored-ID retries | Unit/HTTP regressions pass |
| RECOVERY-05 | Preserve old tasks/drafts and prevent stale state/badge writes | Room migration 1-to-2, narrow updates, fresh serialized badge reads | Host schema/migration verified; Android tests pending |

## 0.1.6 immediate sending
| ID | Requirement | Implementation | Verification |
|---|---|---|---|
| SEND-01 | Send now attempts while visible instead of only scheduling | ForegroundPump + shared OutboxSync | Immediate-dispatch/burst/failure/offline/duplicate tests pass; phone integration pending |
| SEND-02 | No nudge lost as a background/foreground pass ends | APPEND_OR_REPLACE and coalescing pump | Handoff regression passes; WorkManager device validation pending |
| SEND-03 | Show why a send is waiting and actual network phases | StateFlow status + engine progress | Phase regression passes; native screen unverified on device |
| SEND-04 | Explain speech-only offline setting | On-device speech recognition label/explanation | Code verified: synchronization does not read this preference |

## 0.1.7 timezone date correction
| ID | Requirement | Implementation | Verification |
|---|---|---|---|
| DATE-01 | Retain original calendar due date across timezone travel | Account-local midnight encoded as UTC, no due time, literal title | Winter/summer/DST/Bangkok HTTP regressions; Live existing-task date repair/readback passed |
| DATE-02 | Preserve intentional RTM edits and completion during reviewed repair | Exact-ID/snapshot/account guards; audited reconciliation, no recreation | Reviewed remote edit and completed-task status preserved; original records verified after install |

## 0.1.8 Pico family branding
| ID | Requirement | Implementation | Verification |
|---|---|---|---|
| BRAND-01 | Rename application to Pico:VoiceTask | App resource label, settings/dialogs/clipboard, attention notification and current docs | APK label/version/package checked during delivery; original package/signing/data retained |

## Companion: Pico:Memory (development)
The original VoiceTask requirements above remain in force. The separate memory capture, durable filing, relationship indexing, canonical-name migration and retrieval requirements are described in [Pico:Memory architecture](PICO_MEMORY.md). They are not certified by the existing VoiceTask test results.
