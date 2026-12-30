# Mac Remote: plan

Status: for discussion. Nothing under "Connecting from anywhere" is decided or built.
Last updated: 2026-12-30

## Start here next time
**Where we are:** the first version of the Android app is built and published as [v0.1.0](https://github.com/thitainfoHQ/mac-remote-control/releases/tag/v0.1.0). It works in an emulator against a simulated Mac. It has never been used with a real Mac or a real phone.

**Where we stopped:** Tailscale was ruled out, so we need our own way to connect from outside the home. Option A below is recommended, but not agreed yet.

**Do these in order:**
1. Test v0.1.0 on home Wi-Fi with a real phone and Mac (about four steps, no Tailscale needed):
   1. Mac: System Settings → General → Sharing → turn on **Screen Sharing** for your own user only.
   2. Phone: download the APK from the release page and install it.
   3. App: enter the Mac's Wi-Fi IP address, user name and password, then tap **Connect**.
   4. Lock the Mac, tap its password field on the phone, then tap **Type password**.
2. Write the result in the test checklist below.
3. Answer the questions under "To decide", starting with the Mac helper.
4. If both are yes, build the small iroh test connection (Option A, step 1).

**What the app does today:** connects directly to the Mac's Screen Sharing with the Mac user name and password. It accepts only home-network and Tailscale addresses and refuses public ones. The README still recommends Tailscale for use away from home; change that once a replacement works.

**Where to look:** `README.md` for setup and gestures, `CLAUDE.md` for code structure, build commands and the release process, `CONTRIBUTING.md` for the pull request rules.

## Goal
Install one Android app, tap **Connect**, and use the whole Mac from the phone, at home or away: see the lock screen, type the password, open any app.

Requirements so far:
- Nothing third-party for users to install or sign up for. Tailscale is ruled out for this reason.
- Mac screen on top, keyboard and trackpad below, like the iPhone Duo remote apps.
- Open source under MIT: anyone can use it, change it and make money from it.
- Not on the Play Store. APKs are published on GitHub, one tag and release per version.

## Done
- [x] Android app that connects to the Screen Sharing built into macOS
- [x] Touch control, Mac keyboard, trackpad, app buttons, full screen in landscape
- [x] Saved password, locked with fingerprint or phone PIN
- [x] Automated tests, and an emulator run against a simulated Mac
- [x] Public repository, MIT license, v0.1.0 pre-release with APK
- [x] `main` only accepts pull requests; release tags can't be changed

## Next: test on a real Mac and phone
Do this before building anything else. Every option below still uses Screen Sharing, so none of them helps if this fails.

- [ ] Connect over home Wi-Fi
- [ ] **Unlock the Mac from its lock screen** (biggest unknown; reports for macOS 26 are mixed)
- [ ] ⌘ and ⌥ keys, pinch zoom, two-finger scroll, real fingerprint
- [ ] Is the picture smooth enough?

If unlocking fails, a custom Mac helper would have to handle the lock screen. That is much harder and needs its own test first.

## Connecting from anywhere
**The problem:** a home router blocks incoming connections, so the phone can't reach the Mac by itself. Either the Mac connects outward first, or something on the internet has to be reachable. An Android app alone can't solve this.

| Option | User installs | Server needed | Main drawback |
|---|---|---|---|
| **A. Own Mac helper + iroh** (recommended) | Our app, our helper | Only as a fallback relay | We build and maintain a Mac helper |
| B. Own VPN with WireGuard | Our app (WireGuard could be built in), plus setup on the Mac | Yes: a cloud server, or an open port on the home router | Someone has to run the server; harder setup |
| C. Self-hosted Headscale or NetBird | Their VPN app on both devices | Yes | Brings back the extra app we ruled out |
| D. Open a router port to the Mac | Our app | No | Risky and technical; impossible on some internet providers |
| E. Tailscale | Tailscale on both devices, plus an account | No | Ruled out: extra dependency |

A company VPN works because the company runs a server the internet can reach. Options B and C need the same thing.

### Option A in detail
Setup, once: install the helper on the Mac, turn on Screen Sharing, scan the helper's QR code with the phone. After that, just tap **Connect**.

- [iroh](https://github.com/n0-computer/iroh) is an open-source library built into the app and helper, so users never see it.
- It connects the two devices directly when it can, and through a relay when it can't. Traffic is end-to-end encrypted either way.
- Pairing lets the app check it is talking to the right Mac, which it can't do today.
- The helper could also keep the Mac awake while charging.

Steps:
1. Check that iroh works on both Android and macOS, with a small test connection. Stop and rethink if it doesn't.
2. Mac helper: QR pairing, passing the connection to Screen Sharing, a list of paired phones and a way to remove one.
3. Android: scan the QR code, connect at home or away, show whether the link is direct or relayed.
4. Security review, then test on mobile data with a real Mac.
5. Release.

## Known limits
| Mac state | From the phone |
|---|---|
| On, or locked with the screen off | Yes, once the lock screen test passes |
| Asleep | Not reliable, so keep it awake while charging |
| Lid closed | It normally sleeps; leave it open |
| Restarted | FileVault needs the password at the Mac first |
| Shut down | Someone has to press the power button |

Possible later fix for restarts: macOS 26 and later on Apple silicon can [unlock FileVault over SSH](https://support.apple.com/en-ie/guide/security-pdf/sec8447f5049/web), but another always-on device at home would have to pass the connection on.

## To decide
1. Is a small Mac helper of our own acceptable? Option A depends on it.
2. Who runs and pays for a relay if many people use the app? The free public iroh relays have speed limits.
3. Pay for an Apple Developer account? Without one, macOS warns people when they first open the helper.
4. Create a proper Android signing key before sharing widely? v0.1.0 uses a debug key, and changing the key later makes everyone reinstall.

## Later ideas
- Smoother video using Apple's High Performance mode
- Sound, clipboard sync, file transfer
- Automatic checks on pull requests
