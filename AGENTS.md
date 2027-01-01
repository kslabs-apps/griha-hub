# ks-streamflix (Griha Hub)

Free, open-source home media server (macOS/Windows) + phone/Google TV clients + browser pages. Jellyfin (GPL-2.0) is a feature reference only — never copy its code, assets, text, or API.

## Stack & Layout
- Package: `com.ks.streamflix` · minSdk 26 · targetSdk latest stable.
- Server: Kotlin/JVM 17, coroutines, Ktor (Netty), SQLDelight/SQLite, `kotlinx.serialization` (`domain`/`data`/`http`). Port `8742` (`--port`), data in `~/Library/Application Support/KS StreamFlix` / `%APPDATA%\KS StreamFlix` (`--data`).
- Clients: KMP + Compose Multiplatform (`shared/client`); phone/TV player uses `ks-utility` playback engine (Media3/ExoPlayer).
- **5 platform folders** (never rename/merge/remove): `desktop/mac`, `desktop/windows`, `mobile/android`, `tv/google-tv`, `mobile/ios` (`.gitkeep` only).
- Modules: `:shared:{api,server,ffmpeg,pairing,client,desktop}`, `:shared:secrets` [B], `:shared:desktop-client` [A], `:shared:plugins:{web,watch-state,discovery,local-metadata,tmdb,media-info,subtitles,transcode,users,folder-watch,frame-posters,photos,offline}`, flag plugins (`playback-marks` [A], `qr-pairing`/`network-admin` [B], `backup` [C], `remote-access`/`browser-remote` [D]), `:desktop:{mac,windows}` (+ `:client` [A]), `:mobile:android`, `:tv:google-tv`.
- Phase 2 behind `-Pstreamflix.trains=A,B` (`specs/plan-phase2.md`).

## Invariants (do not break)
- **Bare-minimum core:** every non-core feature is a plugin listed by each app entry point.
- **No size/speed budgets:** `./gradlew check` reports metrics, never fails (`specs/quality-budgets.md`).
- **D-pad first & 10-foot UI:** arrow/select/back everywhere; restore focus/row on back; overscan 48dp H / 27dp V; load display-size images & cap cache.
- **Separate phone & TV apps:** same pkg/version/keystore; TV `versionCode` +1B, `leanback` req, `touchscreen` optional, 320×180 banner, `FORM_FACTOR`, `UpdatePlatform.GOOGLE_TV`/`ANDROID`.
- **Desktop server runs until Quit** (menu bar / tray); start-at-login on in PROD / off in DEV; stays awake during playback (`MacSystem.kt`/`WindowsSystem.kt`).
- **Server security & data:** versioned DB migrations (never lose libraries); PBKDF2 passwords; `SecureRandom` tokens; zero telemetry; serve files by item ID inside library folders only; every item route checks `call.visibleItem(core, id)` / `core.access` (hidden = not found).
- **Bundled LGPL FFmpeg** (`gradle/bundled-ffmpeg.gradle.kts`, no libx264); `Ffmpeg.locate` checks `STREAMFLIX_FFMPEG_DIR`, bundled copy, `PATH`; never crash if absent.
- **Open in JaiPlayer:** explicit `ACTION_VIEW` to `com.ks.jaiplayer`, fallback to built-in player.
- **Strings:** apostrophe uses `’` (U+2019). Ask before adding dependencies.
- **`ks-utility`:** pinned submodule at `ks-utility/` (`includeBuild("ks-utility/kotlin")`); never edit inside this repo.
- **Specs:** OKF v0.2 in `specs/` only (`specs/index.md`, `specs/log.md` `# YYYY-MM-DD`).

## Commands (wrap with `../scripts/quiet-build.sh`)
```bash
./gradlew check
./gradlew :desktop:mac:run --args="--library Films=movies:$HOME/Movies" # or --headless
./gradlew :mobile:android:installDebug
./gradlew :tv:google-tv:installDebug
./gradlew -Pcompose.desktop.packaging.checkJdkVendor=false :desktop:mac:packageReleaseDmg installerSizeReport
```
Emulators: `../scripts/emulators.sh start tv` -> `export ANDROID_SERIAL=$(../scripts/emulators.sh serial tv)`. Releases: `vX.Y.Z` (all) or `<platform>-vX.Y.Z`. Use `graphify query` when `graphify-out/graph.json` exists; never read `build/`, `.gradle/`, `graphify-out/graph.json`.
