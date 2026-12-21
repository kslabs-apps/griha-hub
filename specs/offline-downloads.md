---
type: Specification
title: Offline downloads
description: D73 - encrypted in-app downloads on phones, tablets and the desktop client, with caps and expiry per device set on the server, a space check before every download, and playing and reading without the server.
tags: [clients, server, plugins, security, offline]
---

# Offline downloads

Server: plugin `offline` (`shared/plugins/offline`). Apps: `shared/client`, package `downloads`, plugin `DownloadsPlugin` in the phone app and the desktop client; never on Google TV, never in the server app's window. Tests: `OfflinePluginTest`, `DownloadRulesTest`, `DownloadManagerTest`, `DownloadsScreenTest` (pictures in `d73-screenshots/`). Where this differs from the [HomeHub plan](plan-homehub.md), D73 and this page hold.

## What can be downloaded

| Kind | Button | Counts as one | Default cap |
|---|---|---|---|
| Movies | a movie's page | one movie | 5 |
| Series seasons | above a season's episodes | one season (episodes added later join it) | 5 |
| Song albums | an album's page | one album | 5 |
| Documents | a document's page | one document | 10 |

Caps are per profile per device. Only documents the app reads itself (PDF, TXT, MD, CSV, DOCX, XLSX) can be downloaded; anything else would have to leave the app unencrypted. A queued, paused or failed download counts.

## Rules set on the server

On the server computer, `GET /plugins/offline/devices/{id}` sets one device's caps (drop-downs, 0 to 100) and expiry: 30 days (default), 3 months, 1 year, never, or a number 1 to 999 of days, weeks, months or years. The dashboard finds the page through the plugin API (`Core.devicePages`, `PluginContext.addDevicePage`), so `web` does not depend on this plugin. The rules are in `offline.json` (owner-only, in backups), dropped when the device is revoked.

API, `/api/v1/plugins/offline`, also on the remote listener:

- `GET /policy`, device credential only: the check-in. Caps, expiry, and the profiles there are.
- `GET /files?ids=`, device and profile: exact size and version of each file, under the profile's access rules. Photos and videos of a photo library are not sent.

The files come from the core's `GET /api/v1/items/{id}/stream` (access rules, `Range`).

## Expiry, unpairing, removal

- Every check-in starts the time again. The app checks in when it loads the home screen, returns to the front, opens Downloads and before a download.
- Past the time the downloads are kept but locked: "Connect to <server> to keep using your downloads." A clock set back gains nothing (the latest time seen counts).
- A refused (revoked) credential, signing out, or removing the server in the app deletes that server's downloads and keys. A change of profile deletes nothing. A removed profile's downloads go at the next check-in. Removing the app removes the folder.
- A server that cannot be reached changes nothing.

## Space

Checked before every download against the real free space: what stays free is the **larger** of 1 GiB and 10% of the storage (the safest reading of "1 GB or 10%"). Needed: the exact encrypted size plus what waiting downloads still need. Refused with exact numbers; checked again while downloading, which pauses at the floor.

## On the device

- The folder is app-private (Android: `noBackupFilesDir/downloads`; desktop: the client's data folder). Files are ks-utility's `ChunkedAesGcm` (AES-256-GCM in 64 KiB chunks), each with its own key, wrapped by a key in the OS secure store (Android Keystore, macOS Keychain, Windows DPAPI). The records (titles included) and pictures are encrypted too.
- Playing decrypts only what the player reads (ks-utility playback engine, `EncryptedMediaSource`); documents are decrypted into memory. The one seam to these is `OfflineDownloads` and `OfflineMedia`.
- One download at a time, resumed with `Range` from the whole chunks on disk; a file changed on the server starts again.
- A profile with a PIN asks for it before its downloads show without the server (PBKDF2 check kept in the encrypted records; growing waits after 5 wrong tries).
- Nothing is read or made at start unless a records file exists.

## Limits

- Android: no foreground service or notification; a download goes on while the app's process lives and resumes later.
- Android's PDF renderer needs a file: it keeps a plain copy in the app's cache only while opening, then deletes it.
- Separate subtitle files and smaller (converted) copies are not downloaded; subtitles inside the file play.
- A file the device's player cannot play directly will not play offline.
