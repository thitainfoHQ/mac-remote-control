# Mac Remote

An open-source Android app to see and control your Mac. It connects to the Screen Sharing built into macOS, so there is no extra app to write or run on the Mac.

> **Early version.** Tested on an Android emulator against a simulated Mac, but not yet with a real Mac or phone. Unlocking the macOS lock screen is unconfirmed. It gives full control of a Mac, so read the limits below and use it at your own risk.

## Set up the Mac
1. **System Settings → General → Sharing → Screen Sharing**: turn it on, and allow only your own user.
2. Install Tailscale on the Mac and the phone, signed in to the same account. (Not needed for a first test on home Wi-Fi.)
3. Keep the Mac awake while charging, with the lid open: **System Settings → Battery → Options → Prevent automatic sleeping on power adapter when the display is off**.

## Install on the phone
Download the APK from [Releases](https://github.com/thitainfoHQ/mac-remote-control/releases) on the phone, open it, and allow installing from that source when Android asks. It needs Android 11 or newer.

Or build it yourself. Turn on USB debugging (Settings → About phone → tap Build number 7 times, then System → Developer options), plug the phone in, then:

    ./gradlew installRelease

## Use
| Do this | To |
|---|---|
| Tap / double tap / long press the Mac screen | Click / double click / right click |
| Pinch, then drag | Zoom, then move around |
| Trackpad: one finger, two fingers | Move, scroll |
| Trackpad: tap, two-finger tap | Click, right click |
| Tap then drag, or hold **Left** | Drag |
| ⌃ ⌥ ⌘ shift | Stay on until the next key |
| **Type password** | Fingerprint, then types your Mac password and Return into the selected field |
| Turn the phone sideways | Full screen; **Keyboard** brings the keys back |

Only tap **Type password** when a password field is selected on the Mac: it types into whatever is selected.

## Limits and security
- After a restart, FileVault needs the password at the Mac before the phone can connect.
- It can't turn on a Mac that is shut down.
- No sound, clipboard sync or file transfer yet.
- Screen Sharing doesn't encrypt the picture or keys after sign-in, so use Tailscale whenever you're away. The app refuses public internet addresses.

## License
[MIT](LICENSE). This is an independent project, not affiliated with Apple or Tailscale.
