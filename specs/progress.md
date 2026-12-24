---
type: Plan
title: Progress
description: The checkpoint of KS StreamFlix - production version, what is unreleased, what is left to adopt and the next action.
tags: [plan, progress, tracker]
---


# Progress

Updated 2026-12-19. How it is kept: KS-Suite [working method](https://github.com/kumasumit/ks-suite/blob/dev/specs/working-method.md#checkpoints).

## Next step (2026-12-19)

1.12.0 waits for the owner's approval; every device round has passed. On the real Google TV all 23 checks pass (2026-12-19, `5d846b7`), playback included. On the real phone all pass too, in two parts: pairing, Home, every screen in English, documents and PDF first; playback, rotation, profile and Hindi after a break, because the phone was needed. The window that sometimes stood still on Windows (SF-113) is fixed on the branch `fix/windows-window-freeze`: 30 of 30 self-tests of the server pass on the Windows test computer, where 1 of 30 failed before, and 10 of 10 on the Mac. The other places that lay out their content by the width they get (`BoxWithConstraints` in `App.kt`, `PdfViewer.kt`, `DocumentScreen.kt`) were read: none of them holds a drop-down or another window, so the fault cannot come from there.

The update of the server's data (2026-12-19): the data folder keeps its name, so nothing is moved. The only new step, `2.sqm` (a library's display name), was run on copies of the databases of two real servers: every row was kept, and the files are sound. This ran the step itself, not the 1.12.0 server on that data.

## Before it (2026-12-17)

SF-110 ([Names](names.md)) is on the branch `feat/clear-app-names`: the client is Griha Hub Client, the server Griha Hub Server. Not tried yet: the new names on a real phone, TV and Windows computer (`scripts/windows/sf-checks.ps1` looks for the client's new name and for entries left under its old ones). On a Mac with the earlier DEV client, `Griha Hub DEV.app` stays beside the new `Griha Hub Client DEV.app`; delete it by hand.

Before it, 2026-12-16:

Work on the local branch `dev`; nothing is pushed. Done and green (`./gradlew -Pstreamflix.trains=A,B check`): SF-104 and SF-105 (DEV builds and CI), SF-106 ([self-test](self-test.md) of the server app), SF-107, SF-108 ([Names](names.md): Griha Hub), SF-109 (CI on `main`). Also updated on `dev`: `.github/workflows/release.yml` (`desktop-apps` `"self-test": true` for Griha Hub Server, `self-test: mac windows` on tags and rehearsals, `@release` callers with `secrets: inherit`), `.github/workflows/ks-utility-bump.yml` (`@release`), and `privacy-scan.sh` cleanup across tests, device-round scripts, and `specs/`.

1. Before a push: run `scripts/prepush.sh` (note: `ks-utility` submodule `6fd6f9c` still checks `@main` in `suite-check.mjs`, while `ks-utility` `main` checks `@release`). The Mac server's self-test passed on 2026-12-16 at `294999a`, with the new name; run it again after a change to the server or its window ([Self-test](self-test.md)).
2. On a Windows computer: the `.msi` installed over an installed KS StreamFlix Server 1.10.0 or newer (old entry, folder and firewall rules gone, data kept), and the self-test there.
3. Later: the self-tests of the desktop client, the phone and the Google TV app.

## Checkpoint, 2026-12-15 (01:15 IST): 1.11.0 release candidate `cfecc47` (SF-102, SF-103 fixed; DEV build and every device pass green)

**Release candidate: `dev` at `cfecc47`** (plus this docs commit). It replaces `271aaa8`: the independent review of REV-06/07 found two problems in it, both fixed here with regression tests. Approvals: owner D43 (2026-12-14 20:04 IST) for all platforms if every automated test and device pass is green, Windows leaves Beta; owner decision: SF-096 stays in 1.11.0 (D46).

- **SF-102 (documents, AST-049, was P1):** one stalled parser made every document queued behind it time out and be saved as failed for good. Now the time limit counts from the start of the read, a thread that ignores the cancel is abandoned after a short grace and replaced (at most two, then reading pauses and is logged), a read given up for time is saved as `TIMED_OUT` and read again at the next scan, `DocumentIndex.VERSION` is 2, and `close()` stops the scan before the reader. Tests: `ExtractionTimeoutTest`, `DocumentIndexStallTest` (`// issue: SF-102`).
- **SF-103 (update checks, AST-050, was P2):** a failed automatic update check no longer blocks the next one for a day; it is tried again after an hour, the daily time is saved only for a check that got an answer, and a failed manual check never delays the automatic ones. Tests in `GitHubUpdaterTest` (`// issue: SF-103`).
- **Independent re-review of `cfecc47`:** SF-102 and SF-103 accepted, nothing release-blocking; its P3 findings are listed in `issues.md`, "Open items for the next release".
- **Checks:** `scripts/prepush.sh` passed (201 s); CI phase 2 (flags on, playback included) green on `cfecc47` after one re-run (the Windows job's `ClientFlowTest.playsDirectRemuxedAndConvertedThroughTheEngineOnThePinnedKeyOnly` timed out waiting for playing once, passed on the re-run; no code change touched playback); macOS runner jobs were queued or cancelled for lack of a hosted runner and re-run.
- **DEV build (Release run [49363309148](https://github.com/kslabs-apps/griha-hub/actions/runs/49363309148), `1.11.0-dev+cfecc47`, platform all):** every job green after the macOS re-run; Publish skipped (rehearsal).
- **Google TV (`DEVICES=tv NO_PIXEL=1`, `ONLY=home,crawl,docs,pdf,hindi,profile`, DEV server from source):** 21 PASS, no FAIL (documents TXT/MD/CSV/DOCX preview, locked PDF, PDF page indicator, toolbar and Go to page, profile drop-down, Hindi crawl).
- **Mac:** DEV server and client `.dmg` of this build installed in `~/Applications/aiDevTest`; the seeded headless DEV server answered `1.11.0-dev+cfecc47`, `dev: true`, `setupNeeded: false`, TLS only (plain HTTP refused); the DEV client paired by `--dev-pair` and saved its token. Both stopped. No hand click-through of Settings.
- **Windows (`test-windows-host`):** `scripts/windows/sf-checks.ps1` on the DEV `.msi` files of `cfecc47`, `VERDICT=PASS`; production KS StreamFlix Server 1.10.0 unchanged (product code, PIDs, 6 firewall rules).
- **SF-096 (Settings and profile drop-downs, Hindi profile names):** on the TV by the device round (screens seen, English and Hindi); on Mac and Windows only by the automated Compose desktop tests `SettingsDropDownTest` (6) and `SettingsProfileSwitchTest` (2) plus the server's `ProfilesTest` and `DisplayNamesCompatTest`; no hand click-through on either computer.
- Pixel: not used (D43: the TV only).

**Next (not 1.11.0):** D48 as in the checkpoint below; the open items of `issues.md`.

## Checkpoint, 2026-12-15 (00:15 IST): 1.11.0 release candidate `271aaa8` (DEV build and every device pass green)

**Release candidate: `dev` at `271aaa8`** plus harness-only commits (`scripts/device-round/`). Approvals: owner D43 (2026-12-14 20:04 IST, ks-suite-private `decisions.md`): production for all platforms if every automated test and device pass is green; Windows leaves Beta (`platformStatus: {}`, README). Owner decision (2026-12-14 after 23:00): **SF-096 (Settings drop-downs, profile drop-down, Hindi profile names) stays in 1.11.0**. The owner clicks the `production` environment; sessions never do.

- **ks-utility v0.30.0** (`d1cb35e`): moved by the bump workflow itself (run 49313743848, `chore: move ks-utility to v0.30.0` by `github-actions[bot]`, tests passed before it pushed; this verified the AST-018 dispatch). `release.yml` calls ks-utility's workflow at `@main` (`d08fb43`). The full `check` (playback engine reading Matroska SeekHeads through media-core included) passed in the bump run and in `scripts/prepush.sh` (245 s) on the final commit.
- **DEV build (Release run [49348846865](https://github.com/kslabs-apps/griha-hub/actions/runs/49348846865), `1.11.0-dev+271aaa8`, platform all):** every job green (Version, Android and Google TV, Windows, macOS arm64 after one re-run of the failed job: no hosted macOS runner at the first try, then Verify release and Android, Draft release). CI on `271aaa8`: Linux, Windows and macOS green. The DEV artifacts carry no `SHA256SUMS` (DEV builds publish none): the Windows `.msi` hashes were identical in `dev-windows` and `dev-release-files`, and the APKs installed on the TV are the hashes of `dev-release-files`.
- **Google TV (`DEVICES=tv NO_PIXEL=1`, DEV server from source at `271aaa8`):** 21 PASS, 1 SKIP (`settings-rotation`: phone only) and 2 FAIL in the first run, both in the check scripts and not the app: the Language drop-down's list is a separate popup window (`mCurrentFocus` "Pop-Up Window") and the focus guard withheld every key while it was open (`crawl-hi`, `focus-guard`). The guard now accepts the popup when the app is the resumed activity, and a new check `profile-dropdown` (SF-096) was added; rerun `ONLY=profile,hindi`: `profile-dropdown` PASS (dev-owner, dev-kid with lock, dev-viewer with check; Back closes unchanged), `crawl-hi` PASS (Settings in Hindi with drop-downs), logcat PASS, no guard line. Screenshots in `build/device-round/20261214-230751/` and `20261214-232737/`.
- **Pixel:** not used tonight (D43: the TV only). The last Pixel round was on `142b9e9` (24 PASS, 2 FAIL at the end: the launcher took the focus after the Hindi step); it is not a round on the release build.
- **Mac:** `scripts/install-dev-mac.sh` installed the DEV server and client `.dmg` of this build into `~/Applications/aiDevTest`; the DEV server (seeded, headless) answered `1.11.0-dev+271aaa8`, `dev: true`, TLS server ID, no plain HTTP on the network port, owner sees both libraries with folders, the viewer's library answer holds no folder path (SF-088); the DEV client paired by `--dev-pair` and showed Home in Hindi with the "My Media" tiles and the profile button. The Settings and profile drop-down screens on the Mac were not driven by hand (computer-use approval was refused during the scheduled run); the desktop tests `SettingsDropDownTest` and `SettingsProfileSwitchTest` ran in `check`. Both DEV apps stopped.
- **Windows (`test-windows-host`):** `scripts/windows/sf-checks.ps1` PASS on `30da762` (neon, 22:10 IST) and again on the DEV `.msi` files of `271aaa8` (2026-12-15 00:01 IST, `win-test.mjs run-ui-task ... highest`, `VERDICT=PASS EXIT=0`, hashes equal to the run's artifacts): server and client install and uninstall cleanly, firewall rules, bundled FFmpeg, seeded DEV server on its own port with TLS and no plain HTTP, the viewer is sent no folder path, the DEV client paired by the pair file and showed Home. The production KS StreamFlix Server 1.10.0 (version, product code, processes, firewall rules) was unchanged.
- **SF-096 on the desktop (Mac and Windows share one Compose screen):** no hand click-through was done on either computer. Covered by the Compose desktop UI tests, all marked `// issue: SF-096`: `SettingsDropDownTest` (6 tests: a drop-down opens on the chosen item and OK picks, saves and returns the focus; Back closes it unchanged; a long list scrolls; the profile drop-down shows Hindi names, the lock, the Kids label and no Manage profiles for a viewer; the owner has Manage profiles last; labels and drop-downs fit at small sizes and large text) and `SettingsProfileSwitchTest` (2 tests: a PIN profile switches from Settings only with the right PIN and Back leaves Settings unchanged; the shown name falls back to the main name), plus the server tests `ProfilesTest` and `DisplayNamesCompatTest`. They ran in `check` (prepush, macOS) and in CI's Windows job on `271aaa8`, and the 8 client tests were run alone against `271aaa8` (all pass). On the TV the screens were seen on the device in English and Hindi.
- **`ad1c63a` on top of `271aaa8`:** only the device round's script, the spec and these notes; no app code.

**Next (not 1.11.0):** owner decision D48 (2026-12-15 00:05 IST): StreamFlix DEV builds package only the Mac and Windows servers by default, with an opt-in workflow input `desktop-client: true` (for desktop-client changes and the final pre-release DEV round); production tag releases keep Server and Desktop Client. Its own task after 1.11.0.

## Checkpoint, 2026-12-14 (22:10 IST): 1.11.0 DEV Windows pass (`test-windows-host`); `SF-096` and `platformStatus: {}` on `dev`

- **Code integrated on `dev` (`30da762`, pinned to `ks-utility v0.30.0`, release caller `@main`):**
  - `c7fd0c0`: Settings choices as drop-downs, profile drop-down with PIN gate, Kids label, Manage profiles, and Hindi profile names (`SF-096`).
  - `30da762`: added `"platformStatus": {}` to `ks-suite.json` (AST-006 rule for Windows Beta graduation) and `scripts/windows/sf-checks.ps1` (AST-008 status producer; fixed `GET /api/v1/libraries?include=photos&include=songs&include=musicVideos&include=documents` query in follow-up commit).
  - `./scripts/prepush.sh` passed (`178 s`).
- **DEV release rehearsal (`49331981401`, `1.11.0-dev+30da762`):**
  - **Android & Google TV:** built cleanly (`success`).
  - **Windows (`test-windows-host` via `win-test.mjs run-ui-task`):** **VERDICT=PASS (EXIT=0)** on `ks-streamflix-dev-1.11.0-dev+30da762-server-windows-x64.msi` + `ks-streamflix-dev-1.11.0-dev+30da762-windows-x64.msi`. Verified DEV server MSI install, firewall rules (TCP/UDP LocalSubnet), bundled FFmpeg, seeded server TLS + no plain HTTP, owner sees `PC Movies` (1 item), `PC Songs` (1 item), `PC Photos` (5 items), viewer SF-088 folder-path hiding, browser home page, DEV client install & paired window (`client.png` shows `test-windows-host DEV` with all three libraries), clean uninstall of both DEV MSIs, and production `KS StreamFlix Server 1.10.0` untouched.
  - **Pending before 1.11.0 production click:** hosted `macos-15` runner in `49331981401` (re-queued after runner shortage), Mac DEV check, and Google TV overnight `device-round.sh` (`DEVICES=tv NO_PIXEL=1`; `adb connect <tv-address>:5555` returned `Operation not permitted` from this session).

Windows hands-on pass: 2026-12-13 (`test-windows-host` verified on production `v1.10.0`; Windows graduated out of beta on 2026-12-08 owner approval).

Older entries are archived in [archive/progress-archive.md](archive/progress-archive.md).
