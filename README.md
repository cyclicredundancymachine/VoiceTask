# Voice Task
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
Read [outbox recovery](docs/RECOVERY.md), [installation instructions](docs/INSTALLATION.md), [implementation notes](docs/IMPLEMENTATION_NOTES.md), [test summary](docs/TESTING.md) and [device checklist](docs/DEVICE_TESTING.md).
Obtain a personal RTM API key and shared secret and enter them in the app. Authorize write access in the browser. No credentials are needed to build or run mock tests.
The complete original product specification is [REQUIREMENTS.md](REQUIREMENTS.md).

## Verification status
Version 0.1.5: readable Check RTM recovery, explicit local deletion, preserved failure causes, guarded user-approved recreation, safe delayed readback retries and non-destructive recovery audit migration. 55 local tests pass; host SQLite migration checks pass. New Android recovery tests compile but await device execution. Seven earlier Samsung UI/storage/task tests and live offline/reboot/RTM checks passed on the preceding implementation. The Neon cow widget remains unchanged in appearance.
Long battery-restriction stress and some live account/permission scenarios remain unrun; see the test summary.
No backend, raw audio storage, analytics or recurring AI subscription is required. No actual credentials or account-specific diagnostics are included in this repository.
