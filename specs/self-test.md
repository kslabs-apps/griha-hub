---
type: Specification
title: Self-test of the desktop server
description: The built-in self-test of the Griha Hub Server app for macOS and Windows, in DEV builds only, started by KS_SELFTEST=1; what it checks, what keeps it away from the owner's data and network, and how to run it.
tags: [testing, self-test, desktop, server]
---

# Self-test of the desktop server

A DEV build of the server app tests itself when it is started with `KS_SELFTEST=1`: the real server, window and tray item, on a temporary folder and a generated library, ending with one `KS_SELFTEST` line and exit code 0 or 1. The contract and the runner are ks-utility's ([self-test helpers](../ks-utility/specs/self-test.md)). The desktop client, the Android app and the Google TV app have no self-test yet.

# Run it

```bash
./gradlew -PksVariant=dev :desktop:mac:createReleaseDistributable
node ks-utility/typescript/tools/run-selftest.mjs "<the built .app>/Contents/MacOS/<its name>" \
  --app ks-streamflix --required selftest-required.json --timeout 240
```

On Windows the executable is the installed DEV app's `.exe`. The steps that must pass are in `selftest-required.json`.

# What it checks

| Step | What must hold |
|---|---|
| `app.start` | The app starts on the data folder below; its server answers on free ports |
| `server.loopback-only` | The server does not answer on any of this computer's home-network addresses |
| `u4.upgrade` | Data of the first release (database schema 1) is upgraded: the owner's password, the library and its film keep their IDs |
| `library.scan` | Films, an episode and a document are found with their names |
| `sign-in.wrong-password`, `sign-in` | A wrong password is refused, the right one signs in |
| `pair.wrong-pin`, `pair` | A wrong PIN is refused and leaves no device; the right one pairs, over the pinned connection of the phone and TV apps |
| `library.browse` | The paired device sees the four items, and no folder of the server |
| `stream.range` | A byte range is exactly those bytes of the file; without a credential it is refused |
| `window.home`, `window.film`, `window.document` | The window shows the library, opens the page of one of two films and the CSV file |
| `u2.theme` | Dark and Light change what is drawn |
| `u3.window` | Settings, the home screen and a library in a small (480 × 560) and a large (1280 × 860) window: nothing overlaps, is cut off or lies outside |
| `u1.language` | The same in Hindi, with no English left but names; then English again |
| `tray.close-window`, `tray.open-window` | Closing the window leaves the app in the tray with its server answering; Open shows it again |
| `tray.quit` | The tray menu's Quit ends the app and the server no longer listens |
| `restart.data-kept` | Started again on the same data: the same server key, the pairing, the libraries and the watch progress |

The window is used through what it tells a screen reader (Compose's semantics): no mouse or keyboard event is made.

# What it never touches

- **The owner's data and settings:** the data folder is in a temporary folder, removed at the end; the window's settings are in memory; the server's secrets are files there, not in the Keychain or DPAPI (the secure store is therefore not tested here).
- **The home network:** only `127.0.0.1` on free ports. The `discovery` plugin, which listens for the devices' broadcasts, is left out.
- **The system:** no start at login, no staying awake, no firewall question, no notification, no update check. A TMDB key is not needed.
- **The owner's work:** on macOS the app has no Dock icon, its window cannot take the focus and goes behind the others.

Passwords and the PIN are random in each run and are not printed. On a failure the window's own drawing is saved as `failure.png`.

# Not in production

The code is in `shared/desktop/src/selfTestMain`, which only `-PksVariant=dev` compiles, with ks-utility's `utility-selftest`. A production build compiles `src/noSelfTestMain` instead, a function that always says no. `SelfTestBuildTest` checks both, and `scripts/check-no-self-test.sh` looks through the built jars.
