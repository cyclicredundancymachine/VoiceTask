# Pico:VoiceTask
Formerly **Voice Task**. Part of the Pico application family.

A lightweight native Android capture widget for Remember The Milk.

![Cow icon](docs/images/cow-neon-preview.png)

![Capture preview](docs/images/capture-pill.png)

Tap the compact cow widget, speak, and wait five seconds. Touch the text to edit and require Save. Save commits immediately; Discard/Back cancel; Retry starts over. The mint capture pill opens over the home screen in its own task.

## Reliability
Accepted tasks are committed to Room before acknowledgment or network calls. Their local due date, timezone, account and UUID are frozen. WorkManager recovers queued records after interruption and reboot. RTM titles remain literal, priority is 1 and due dates have no time.
A lost creation response becomes uncertain and requires review. The app never blindly recreates it. Stored remote IDs support safe field-update retries; success requires remote readback.
Native offline-only recognition never silently falls back to cloud audio. Android 12+ with an installed local model is required for guaranteed native offline voice. Manual entry is available.

## Build
Use JDK 17 or 21, Android SDK 36/build-tools 36.0.0, and set JAVA_HOME and ANDROID_HOME.

    ./gradlew assembleDebug testDebugUnitTest lintDebug assembleDebugAndroidTest

On Windows use gradlew.bat, or tools/build.ps1. The official Gradle wrapper is included. Minimum Android version is 8.0/API 26.
APK: app/build/outputs/apk/debug/app-debug.apk.

## Setup and testing
Read [sending and sync status](docs/SCHEDULING.md), [outbox recovery](docs/RECOVERY.md), [installation instructions](docs/INSTALLATION.md), [implementation notes](docs/IMPLEMENTATION_NOTES.md), [test summary](docs/TESTING.md) and [device checklist](docs/DEVICE_TESTING.md).
Obtain a personal RTM API key and shared secret and enter them in the app. Authorize write access in the browser. No credentials are needed to build or run mock tests.
The complete original product specification is [REQUIREMENTS.md](REQUIREMENTS.md).

## Verification status
Current application name: **Pico:VoiceTask**, version **0.1.8 / code 9**. This release updates the Android application label, in-app references and attention notification. Package ID, signing identity, stored tasks/drafts and RTM account configuration are retained. See [branding and update compatibility](docs/BRANDING.md). Build, lint, all 65 JVM tests and instrumentation compilation passed on December 21, 2026. In-place Samsung installation, exact on-screen name, unchanged task/draft data and existing RTM authorization were verified.

Version 0.1.7 / code 8 fixes date-only RTM submission west of UTC: the frozen date is encoded as midnight in the verified RTM account timezone and sent as explicit UTC with parse=0 and has_due_time=0. Titles remain literal and verification remains strict. Build/lint/65 JVM tests and instrumentation compilation passed on December 17, 2026. Same-signer in-place installation and live existing-task date readback passed on Samsung, including preservation of reviewed remote edits and completion status. Broad foreground lifecycle/JobScheduler stress and other previously listed unrun scenarios remain unverified. See [date and timezone behavior](docs/DATES.md).

Historical 0.1.6 verification follows:
Version 0.1.6 adds direct foreground sending, visible sync phases, foreground retry timers and durable background requests that are not discarded at worker handoff. On-device recognition does not disable RTM sync. Build/lint and 62 local tests pass; new Android tests compile. Actual foreground lifecycle/JobScheduler testing on the phone remains pending. Earlier real-device/offline/reboot/UI results are historical; see the test summary.
Long battery-restriction stress and some live account/permission scenarios remain unrun; see the test summary.
No backend, raw audio storage, analytics or recurring AI subscription is required. No actual credentials or account-specific diagnostics are included in this repository.

## Pico:Memory (in development)
A separate companion capture and memory organization workflow is being developed. It uses durable original captures, scheduled filing, category pages, people and event indexes, and source-linked relationships. See [Pico:Memory architecture and organization](docs/PICO_MEMORY.md) for responsibilities, review, identity migration, privacy and verification boundaries. This development documentation does not change the public Pico:VoiceTask release or its RTM behavior.
