# Griha Hub (`ks-streamflix`)

Open-source home media server (`com.ks.streamflix`, Class B) with macOS/Windows server apps, Android/Google TV clients, and browser pages. Jellyfin (GPL-2.0) is a feature reference only — never copy its code, assets, text, or API.
Read `specs/index.md` first, then open only the spec page you need.

## Where Things Are

- `shared/api/` — wire models (`/api/v1`) and shared API error texts.
- `shared/server/` — bare-minimum server core (libraries, scanner, DB, HTTP API, direct play, plugin API).
- `shared/plugins/<id>/` — server plugins (`web`, `watch-state`, `discovery`, `local-metadata`, `tmdb`, `media-info`, `subtitles`, `transcode`, `users`, `folder-watch`, `frame-posters`, `photos`, `playback-marks`, `qr-pairing`, `network-admin`, `backup`, `remote-access`, `browser-remote`, `offline`).
- `shared/ffmpeg/`, `shared/pairing/`, `shared/secrets/` — FFmpeg runner, J-PAKE/QR pairing, Keychain/DPAPI stores.
- `shared/client/`, `shared/desktop/`, `shared/desktop-client/` — shared KMP/Compose client and desktop hosts.
- `desktop/mac/`, `desktop/windows/` (+ `client/`), `mobile/android/`, `tv/google-tv/`, `mobile/ios/` (`.gitkeep`).
- `specs/` — OKF v0.2 specs, `progress.md`, `issues.md` (`SF`), `log.md`, and `archive/`.

## Commands

Wrap heavy Gradle builds with `../scripts/quiet-build.sh` (16 GB RAM build lock):

- Checks/tests/lint/lang: `../scripts/quiet-build.sh ./gradlew check`
- Run macOS server app: `../scripts/quiet-build.sh ./gradlew :desktop:mac:run --args="--library Films=movies:$HOME/Movies"`
- Run server headless: `../scripts/quiet-build.sh ./gradlew :desktop:mac:run --args="--headless"`
- Install Android / TV debug: `../scripts/quiet-build.sh ./gradlew :mobile:android:installDebug` / `:tv:google-tv:installDebug`
- Package macOS `.dmg` (Homebrew JDK): `../scripts/quiet-build.sh ./gradlew -Pcompose.desktop.packaging.checkJdkVendor=false :desktop:mac:packageReleaseDmg installerSizeReport`
- Phase 2 flags: `-Pstreamflix.trains=A,B`. Server listens on `:8742` (`--port`, `--data`).

## Rules Broken Most Often

1. **Author & zero AI attribution (D60):** Commit with the git name that is already set, with no Co-authored-by or AI attribution lines.
2. **Core stays bare minimum & access checks:** Put features in `shared/plugins/<id>/`, never core. Never follow request file paths — serve by item id after `call.visibleItem(core, id)` / `core.access`.
3. **Never edit `ks-utility/` here:** Change it in `ks-utility`, tag it, then bump the submodule pin. Keep all 5 platform folders.
4. **Separate phone/TV apps & D-pad/10-foot UI:** TV `versionCode` adds `1_000_000_000`; overscan margins 48dp × 27dp; restore focus on Back; use ’ (U+2019) in UI apostrophes.
5. **Security & bundled LGPL FFmpeg:** PBKDF2 hashes + `SecureRandom` tokens, no telemetry, schema migration for every DB change, and never crash if FFmpeg is missing (`BundledFfmpegTest` verifies LGPL-only build).
6. **Testing & round limit (D80):** Every bug found in real use or testing gets a small, fast test that shows it, then the fix. The test stays in the suite for good. If it can't be automated, add a short check to the device round. A test round, and the whole suite, takes 20 minutes at most.

Read `specs/constraints.md` for full platform/server constraints.
