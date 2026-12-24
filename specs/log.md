---
type: Log
title: Log
description: Dated log of changes to Griha Hub specifications.
tags: [log]
---

# 2026-12-22
- [Backup and restore](backup-restore.md): the encrypted export holds only the D73 list plus playlists, photo albums and intro and credits marks (no browser sign-ins or home-network administrator; [Browser access](browser-remote.md), [Administration from the home network](network-admin.md)); new: forget all linked devices, remove all profiles, reset server. Removing a Kids profile asks for the owner’s PIN.
- [Offline downloads](offline-downloads.md): new (D73): plugin `offline`, the apps' download manager and Downloads screen.

- [Settings page](settings-page.md), [viewing profiles](viewing-profiles.md): D73 client UI: Settings in one box per section; "Who’s watching?" as circles with a Sanskrit second line and an Add circle; screenshots in `specs/d73-screenshots/`.
- [Viewing profiles](viewing-profiles.md): the server dashboard's boxes, the Profiles page with circular pictures and the one profile form (D73); [Settings page](settings-page.md): Sanskrit display names; [Theme](theme.md): the dashboard's theme is a drop-down.

# 2026-12-17
- [Names](names.md): the client is called Griha Hub Client (Griha Client under its icon on a phone or TV); Griha Hub alone is the product ([Issues](issues.md): SF-110). [Desktop client](desktop-client.md), [DEV variant](dev-variant.md), [DEV test server](dev-test-server.md), [Benchmark](benchmarks.md) and [VPN guide](vpn-guide.md) use the names.

# 2026-12-16
- [Issues](issues.md): SF-109 (CI runs on pushes to `main` and on every pull request); [Overview](overview.md), [Constraints](constraints.md) and [DEV test server](dev-test-server.md) name `main`.
- [Names](names.md): new; the app is called Griha Hub, its server Griha Hub Server, and what never changes ([Issues](issues.md): SF-108). The specs that describe the app as it is say so; `CHANGELOG.md` is new.
- [Self-test of the desktop server](self-test.md): new; a DEV build of the server app tests itself with `KS_SELFTEST=1` ([Issues](issues.md): SF-106). It found SF-107 (a Retina Mac's window could not be smaller than 960 × 720), fixed.
- [Issues](issues.md): SF-104 (a DEV build packages the desktop servers only; the input `desktop-client` adds the client), SF-105 (no push or pull request starts a macOS job); [Desktop client](desktop-client.md), [DEV test server](dev-test-server.md), [Validation](validation.md) and [Media server plan](media-server-plan.md) say so.

# 2026-12-15
- [Issues](issues.md): open items for the next release added (P3 findings of the re-review of SF-102, SF-103, SF-097, SF-100). [Progress](progress.md): 1.11.0 release candidate `cfecc47`.
- [Issues](issues.md): SF-102 fixed (documents: a stalled parser no longer fails the documents behind it; a read given up for time is retried at the next scan; the index version is 2; the scan stops before the reader); SF-103 fixed (a failed automatic update check is tried again after an hour, the daily time is kept for answered checks).
- [DEV test server](dev-test-server.md): the device round's focus guard accepts a drop-down's popup window, and a new check `profile-dropdown` covers the Settings profile drop-down (SF-096); 1.11.0 release candidate `271aaa8` checkpoint in [Progress](progress.md).

# 2026-12-14
- [Issues](issues.md), [Settings page](settings-page.md): SF-096 built (Settings drop-downs, the profile drop-down with the PIN gate, Kids label and Manage profiles, Hindi profile names in `names.json`); the spec names the Devanagari initials rule and the owner's decision (2026-12-14) that Manage profiles on a device shows where profiles are managed.
- [Settings page](settings-page.md): new, owner-approved 2026-12-14: Settings choices as drop-downs (Appearance, Server and profile, Playback, App updates), the profile drop-down (pictures, PIN locks, Kids label, Manage profiles for the owner) and optional per-language profile display names (Hindi first) stored in `names.json`.
- [DEV test server](dev-test-server.md): `DEVICES=tv` (or `NO_PIXEL=1`) runs the device round on the TV only, connected by its address, without connecting the owner's Pixel.
- [DEV test server](dev-test-server.md): device round on DEV 4ee796a, three FAILs traced to the round's checks, no app defect: `series-name` (the seed makes one shows library, renamed "TV Shows"; the My Media card shows its name and, by design, its kind "Series" under it; the check now fails only on a "Series" that is not that kind line), phone `rotate-button` (the controls hide 3 s after a touch while a video plays and the tap landed after; the check now pauses so the controls stay, taps Rotate from that dump, keeps the dump as `rotate-before.xml`, and plays on before Back), TV `crawl-hi` (SQUEEZED 'गाने' was a two-letter word on one line: the crawl's analyzer counts code points; the round now counts visible letters).
- [DEV test server](dev-test-server.md): `scripts/device-round.sh` runs the whole StreamFlix DEV device round (seeded server, generated test data, Google TV and Pixel in parallel, PASS/FAIL/SKIP per check with a screenshot) with one command; skill `streamflix-device-round`.
- [Issues](issues.md): SF-095 fixed (a library list comes back from a document where it was left, and a card whose picture was missing once asks again instead of staying a letter).
- [Issues](issues.md): SF-094 fixed (Photos album names no longer show the end of a server folder path to anyone but the owner; a clashing album is "Trip (1)" for a viewer).
- [Issues](issues.md): SF-093 fixed (a WebP profile picture is converted to JPEG, not PNG: the bundled FFmpeg has no PNG encoder, so WebP avatars were refused on the desktop apps).
- [Issues](issues.md): SF-092 fixed: the desktop client tests keep every app they make and cancel and join it before Main is reset (`TestApps.release`), after a Windows CI run failed with "Dispatchers.Main is used concurrently with setting it".
- [Issues](issues.md), [HomeHub plan](plan-homehub.md): SF-088 fixed (library routes send folder paths only to the owner); SF-089 fixed (renaming a library needs `displayName` in the body, 400 otherwise, `null` resets); SF-090 fixed (libraries are listed in the fixed order Movies, Series, Songs, Music Videos, Photos, Documents); SF-091: owner rule "a kind with no files shows nowhere, with files shows everywhere", locked by a test of tiles and shelves.
- [Issues](issues.md): SF-086 fixed (the phone's PDF toolbar wraps with small named buttons, the page number opens Go to page, the title shares the Back row in a short window); SF-087 fixed (the page number is the page filling most of the view).
- [Issues](issues.md): SF-083 fixed (a library list opens at the item last opened and focuses it on a TV, even far down); SF-084 fixed (a TV's PDF "Go to page" is a button with a picker, every toolbar control reachable with the remote); SF-085 fixed (documents open focused: first block, first sheet row or "Open in another app"; the PDF pages show a focus ring).
- [Phase 2 plan](plan-phase2.md): the phone player turns (owner-approved, item 8): upright 16:9 picture with details below, Rotate, Full screen, Lock rotation, Exit full screen, Back from full screen returns to upright, Settings, Playback, Screen rotation (Follow the phone, Landscape for video, Keep upright; English and Hindi); built on ks-utility `playback-ui` at `dev` `29c39fa`. Phone only; TV and desktop unchanged.
- [Issues](issues.md): SF-082 fixed: a race in a client test (saved server address refreshed from discovery).
- [Issues](issues.md): SF-081 fixed: the Android apps leave out every desktop native folder (`natives/**`), not only macOS's; found by the APK check on Linux CI.
- [Issues](issues.md), [Windows firewall rule](windows-firewall.md): SF-079 fixed (the document reader shows "No app on this device can open this file." when the device cannot open the file); SF-080 fixed (the server installer also removes the Windows-prompt rules and every other rule of its own program path before adding its one pair).
- [HomeHub plan](plan-homehub.md), [Issues](issues.md): the six libraries are built: the server dashboard always shows Movies, Series, Songs, Music Videos, Photos and Documents, each with Add folder (a library is emptied by removing its folders, never removed; "Not used on this server. Add a folder to use it."); "Series" (सीरीज़) is the default name of the `shows` kind; the owner can name each library (`PUT /api/v1/libraries/{id}/name`, 1 to 40 characters, DB schema 3 with migration `2.sqm`) and every client shows that name; apps and browser pages hide a library with no file; an unknown kind is refused (SF-078).
- [HomeHub plan](plan-homehub.md): PDFs are shown in the Documents viewer on every client with the OS renderers (ks-utility `5a20b88`: PDF renderers, KU-042): renderer opened only for a PDF and closed when its screen goes, pages rendered as they come into view into a bounded cache, page jump and zoom, failures in words; Android APKs carry no desktop natives (checked).
- [HomeHub plan](plan-homehub.md), [Media server plan](media-server-plan.md), [Issues](issues.md): the Documents library's server side is built as plugin `documents`: search by name and content (TXT, MD, CSV, DOCX, XLSX; SQLite FTS5; `GET /api/v1/plugins/documents/search`, with the matched snippet, per-profile library access) and first-page or text thumbnails served by `/items/{id}/image/poster` (SF-076, SF-077).
- [Issues](issues.md): SF-075 fixed: an MKV whose Tracks element comes after its Clusters is remuxed (streams copied into HLS) for Android and Google TV; desktop keeps direct play. [Media server plan](media-server-plan.md): the decision names this case.
- [Issues](issues.md): SF-074 fixed: files say "No app on this device can open this file." (not "video"), no subtitle row or "0 KB" for files, Back from an orphan file page goes to its list.
- [HomeHub plan](plan-homehub.md): owner goals for the document viewer: stable, fast to start and open, easy and pleasant to use.
- [HomeHub plan](plan-homehub.md): owner decisions: six libraries (Music Videos stays; Songs is audio and lyric videos), "Series" is the default name of the `shows` kind and each library can be renamed on the dashboard (for example "TV Shows").

- SF-073 fixed: ks-utility pinned to `f78daba` (KU-041, no StAX); the Android stopgap is removed and Word and Excel are previewed in the app on every platform.
- SF-057, SF-062 to SF-066, SF-068 fixed with regression tests; Windows firewall rules deduplicated on upgrade; Windows no longer Beta; ks-utility pinned to `dev` `1997936` (file-engine) with the release caller at `@dev` for the DEV build (Claude, taking over from neon's worker).

Older entries are archived in [archive/log-archive.md](archive/log-archive.md).
