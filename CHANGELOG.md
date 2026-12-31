# Changelog

All notable changes to Griha Hub, named KS StreamFlix before. Versions follow [SemVer](https://semver.org/); the version comes from the git tag. Earlier releases are described on their release pages.

## [Unreleased]

## [1.16.0] - 2026-12-31

### Added
- **Slim left navigation rail:** Desktop and Google TV now feature a slim left navigation rail with quick access to your libraries and a built-in server switcher.
- **Compact Continue Watching Spotlight:** Home opens with a compact spotlight for your next video to pick up, with quick Resume and Details actions.
- **Unwatched episode badges:** Series posters now display unwatched episode counts so you can see what is left to watch at a glance.
- **Pre-play pickers:** Choose the season, audio track, and subtitles right from the details screen before playback starts.

### Improved
- **Slimmer, faster Mac and Windows apps:** Desktop builds are smaller and launch faster, with a sharper app icon on Windows.
- **Instant poster caching:** Posters and artwork are now cached so browsing your libraries feels instant and uses less data.
- **TV back-button focus return:** Pressing Back on Google TV returns focus to the item you opened instead of jumping to the top.
- **Cleaner Hindi text spacing:** Adjusted line spacing so Hindi titles and descriptions read more comfortably without clipping.

## [1.15.0] - 2026-12-31

### Improved
- **Much faster Home, library, and Continue Watching:** the server now checks library permissions once per request, loads only the fields needed for list screens, reuses cached film lengths in memory, and uses two new database indexes to sort libraries and find series episodes quickly without changing the database format.
- **Desktop player dropped-frames counter:** Mac and Windows clients now report dropped video frames live during playback in the playback details view.

## [1.14.2] - 2026-12-30

- **Mac:** Griha Hub Server can convert films and read their details again. In 1.14.1 macOS refused to start the bundled ffmpeg and ffprobe, because they were signed without the permission to load their own libraries. Each release build now starts both once after signing.

## [1.14.1] - 2026-12-29

- **Mac:** the first Mac version of 1.14: Griha Hub Server and Client are the same as in 1.14.0, which was released for Android, Google TV and Windows. The release plan now says from which version on the installed apps take only their own file.

## [1.14.0] - 2026-12-29

- **KS Core `v0.40.0` with the shared updater:** Migrated server and client (macOS, Windows, Android, Google TV) onto `SharedAppUpdates`, `UpdatePopup`, `UpdatesSection`, `HttpsUpdates`, `DesktopUpdateInstall`, and `AndroidUpdateInstall`. Legacy `update.auto` migrates automatically to `update.automatic`, and `UpdatePopup` waits whenever playback is active (`isBusy`).
- **Simplified Settings:** Replaced bordered section boxes and decorative icons with calm, flat, centered sections, subtle hairlines, `>= 48 dp` touch targets (including Back), and synced English/Hindi copy.
- **Problem journal & "Report a problem":** Added local-only sealed offline queue scoped per server (deleted when its server is removed), uncaught-exception `AUTO_CRASH` startup handler (synchronous `commit()` on Android and `flush()`/`sync()` on desktop), and live playback telemetry wiring across Android/TV and desktop players.
- **Local "Ends at" clock:** Formats finish times in the device's local time zone and Android 12/24-hour preference (`DateFormat.is24HourFormat`).
- **Performance & reliability:** Lowered macOS folder-scan churn, added conversion rate-limit & idle stop, started FFmpeg timeouts at process launch, added MKV `Cues` / MP4 `stss`+`elst` keyframe indexing, reduced idle polling (`20 s`, paused in background), and capped desktop JVM heaps at `-Xmx512m` with G1GC.
- **Release & test infrastructure:** Added `release-build.json` (Server and Client in one plan), `scripts/mac/` signing helpers, platform-routed `release.yml`, permanent responsive UI matrix in `test-suite/`, and switched device-round seeding to read-only `~/Media` plus `~/aiDevTest/format-samples`.
- **Posters and matching:** Better matching of films and series with TMDB, a Series page with seasons, Specials and "Resume", a dashboard that says when posters are off and why, and "Search again".
- **Google TV:** New look with a clear highlight, pictures to the edges, and a remote that no longer gets stuck on series with many seasons.
- **Buttons keep their place** while details load; genres, quality labels and the story are shown below them.
- **Faster on each device:** start-up profiles for phone and TV, the search for intros reads each episode once and steps aside while somebody watches.

## [1.13.1] - 2026-12-29 (never released on its own; part of 1.14.0)

- **Mac and Windows: an update is opened only when it is proven to be ours (SF-114, SF-115).** Griha Hub Server accepted a release without a checksum list, and Griha Hub Client did not check the signature at all. Both now refuse an update that has no valid signature, with a short message; nothing is opened and the installed version stays.
- **Griha Hub Client on a Mac:** a checked update is put in place by the app itself, which closes and opens again, as Griha Hub Server already does.
- Updated `ks-core` to `v0.37.0`.

## [1.13.0] - 2026-12-22

- **Circular profiles & boxed Settings:** circular profile picker across phone, Google TV, and desktop with profile picture upload, Sanskrit display names, and boxed sections in Settings and the Server web dashboard (with language and theme drop-downs).
- **Encrypted offline downloads:** download media for offline viewing in the phone and desktop client with per-device storage caps, expiry, and check-in controls.
- **Complete `.ksbackup` export & safe data clearing:** backups now include playlists, photo albums, and intro/credits marks; removing Kids profiles asks for the owner PIN; forget devices, remove profiles, or reset server data cleanly, and new Android/TV installs start empty (Android auto-backup disabled).
- **Lower idle CPU & faster server responses:** SQLite WAL pragmas and read-only session checks eliminate per-request database writes; folder watching stops re-walking already-watched libraries every 10 seconds.
- **Zero-403 updater & `ks-core`:** updated to `kslabs-apps/ks-core v0.34.3` with CDN fallback for update checks.

## [1.12.0] - 2026-12-19

- **New name: Griha Hub (SF-108, SF-110).** KS StreamFlix is now called Griha Hub, and each of its two apps says what it is: **Griha Hub Server** on the computer with your films, **Griha Hub Client** on the phone, Google TV, Mac or Windows PC you watch on (“Griha Client” under its icon on a phone or TV). The first screen of each says what it is for. Your libraries, users, watch history, settings and paired devices stay.
- **Install this version once by hand.** The KS StreamFlix versions look for updates at the old address, so they do not find this one. Later versions update themselves again.
- **On a Mac:** drag the new apps into Applications and open them. Once they have opened, delete the old **KS StreamFlix Server** and **KS StreamFlix** from Applications.
- **On Windows:** the installers remove the old programs and keep your data. Open Griha Hub Server once afterwards: if it starts when you sign in, that works again from then on.
- **Smaller windows on a Retina Mac (SF-107):** the window can be made as small as on other displays.
- **Smaller windows on a scaled Windows display (SF-112):** at 125% and more the window can be made as small as on other displays.
