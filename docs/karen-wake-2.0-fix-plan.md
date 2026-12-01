# Karen Wake 2.0 fix plan

## Goals
- Recreate AudioRecord and Recognizer after Android Assistant takes microphone focus.
- Retry safely after temporary AudioRecord read failures.
- Expand wake-phrase matching to common Indian-English pronunciation variants while keeping false activations low.
- Keep the foreground service independent of the Activity lifecycle.

## Android limitations
- Force-stopping the app terminates its service; wake listening cannot continue until the app is opened again.
- Microphone access and background execution remain subject to Android and device-vendor restrictions.

## Validation
- Test repeated wake cycles after Assistant closes.
- Test Home and Recents dismissal separately.
- Confirm microphone permission and foreground-service notification behavior.
- Build and install a fresh debug APK after implementation.
