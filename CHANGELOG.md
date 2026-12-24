# Changelog

All notable changes to Griha Hub, named KS StreamFlix before. Versions follow [SemVer](https://semver.org/); the version comes from the git tag. Earlier releases are described on their release pages.

## [Unreleased]

## [1.14.0] - 2026-12-24

- **Smoother playback start:** the first part of a converted film is sent only when it is complete.
- **Edit profiles from a paired device:** the owner can now edit profiles directly from a paired device.
- **Faster lists:** four new database indexes speed up browsing lists.
- **Improved drop-downs and profile picker:** clearer, smoother selection in Settings and profile switching.
- Updated `ks-utility` to `v0.35.0`.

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
