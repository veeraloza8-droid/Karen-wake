# Karen Wake

An Android prototype that listens for “Hey Karen” using an offline Vosk speech-recognition model.

## Build and install
GitHub Actions builds a debug APK on every push to main.
1. Open the repository's Actions tab.
2. Open the latest “Build Karen Wake APK” run.
3. When it succeeds, download the `karen-wake-debug-apk` artifact.
4. Extract the ZIP to find `app-debug.apk`, then install it on your Android phone.
5. Grant microphone permission, open Karen Wake, and tap START LISTENING.

The first start downloads the English speech model; after that, recognition runs locally. Keep the ongoing notification visible while listening.

## Important limitations
This is an experimental prototype, not a guaranteed system-level hotword service. Android may restrict microphone foreground services or launching the system assistant while locked or in the background. Battery use can be significant. It does not save recordings; the recognition model processes microphone audio on-device after the model download.
