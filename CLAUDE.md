# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Open-source Android app (Kotlin, Jetpack Compose) that views and controls one Mac through the Screen Sharing server built into macOS. Setup and gestures are in README.md.

## Commands
Java isn't on the PATH; use Android Studio's:

    export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    ./gradlew testDebugUnitTest assembleRelease
    ./gradlew testDebugUnitTest --tests '*RfbClientTest.reportsAWrongPassword'   # one test
    ./gradlew installRelease                                                     # phone over USB

Use the release build on a phone. Debuggable builds decode the screen much more slowly. Release is signed with the local debug key on purpose.

To try the app without a Mac, run the simulated one and connect the emulator to `10.0.2.2:5999` (user `me`, password `Secret 1!`). It logs the input it receives. It holds the Gradle lock for 15 minutes:

    FAKE_MAC_PORT=5999 FAKE_MAC_LOG=/tmp/events.log ./gradlew testDebugUnitTest --rerun --tests '*runFakeMac'

## Releases
Every version gets a `vX.Y.Z` tag and a GitHub release with the APK. Bump `versionCode` and `versionName` in `app/build.gradle.kts` through a pull request. Once it is merged, update local `main` and run `scripts/release.sh NOTES_FILE`.

GitHub rejects direct pushes to `main` for everyone, and published `v*` tags can't be moved or deleted.

APKs must always be signed with the same key (currently the maintainer's local debug key), or phones refuse the update.

## Architecture
- `rfb/` is the protocol and has no Android imports, so it runs in JVM tests. `RfbClient` has a reader thread and a single-thread sender; decoded pixels go to a `PixelSink`. `FakeMac` in the tests is the matching server.
- `MacSession` (ViewModel) owns the connection and all session state. Its public members are main-thread only, and callbacks from an old connection are dropped by comparing `client`.
- `MainActivity` runs the fingerprint prompts. `SecretStore` holds the password, encrypted with a Keystore key that needs authentication for every use.
- `ui/Viewport` maps between phone and Mac coordinates; both the touch display and the trackpad go through it.

## Protocol facts that aren't obvious
- Sign-in is Apple's undocumented security type 30 (Diffie-Hellman + AES-ECB). The client answers `RFB 003.008` to the Mac's `003.889` to stay on the standard protocol.
- The Mac expects Command as `Hyper_L` (0xffed) and Option as `Meta_L` (0xffe7).
- Type 30 doesn't authenticate the server and the session isn't encrypted. That is why `isPrivateAddress` blocks public addresses; don't loosen it.
