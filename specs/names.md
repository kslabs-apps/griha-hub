---
type: Policy
title: Names
description: The product is called Griha Hub since 2026-12-16, its two apps Griha Hub Server and Griha Hub Client; what people see has the new name, and everything an installed copy is found by keeps the first one, KS StreamFlix.
tags: [names, identity, upgrade, dev-variant]
---

# Names

The owner renamed KS StreamFlix to **Griha Hub** on 2026-12-16, and on 2026-12-17 asked that its two apps be told apart by their names: the one that serves and the one that plays. This replaces the name planned in [KS HomeHub](plan-homehub.md). Older specs, the plans and the [issues](issues.md) keep the name of their time.

| People see | Name | DEV |
|---|---|---|
| Client (phone, Google TV, Mac, Windows): system app list, notifications, window, installer, shortcuts | Griha Hub Client | Griha Hub Client DEV |
| The same, under the icon on a phone's or TV's launcher, which cuts longer names | Griha Client | Griha Client DEV |
| Server app (Mac, Windows) | Griha Hub Server | Griha Hub Server DEV |
| The product as a whole: browser pages, TV banner, README title | Griha Hub | Griha Hub DEV |
| Windows Start menu folder | KS Labs | KS Labs |

The names are written in Latin letters in Hindi too. A text says **Griha Hub Client** or **Griha Hub Server** wherever it sends the reader to one of the two apps; **Griha Hub** alone is the whole. On Android the two client names are the application's label and the activity's (`appLabel`, `launcherLabel` in `build.gradle.kts`). The first screen of each app says in one line what it is for (`client.connect.purpose`, `client.desktop.purpose`, `web.setup.intro`).

# What never changes

`NamesTest` (`:desktop:windows:test`) pins these.

| What | Value (DEV) | Why |
|---|---|---|
| Application and bundle IDs | `com.ks.streamflix`, `com.ks.streamflix.client` (`.dev`) | An update replaces the installed app; a Mac keeps its permissions |
| Windows UpgradeCodes | as in the two `desktop/windows` build files | The installer removes the program with the old name |
| Server data folder | `KS StreamFlix` (`KS StreamFlix DEV`) | Libraries, users, watch history, the server's key and its paired devices |
| Settings | `com/ks/streamflix/client` and the other nodes | The window's settings |
| Start at login | the LaunchAgent `com.ks.streamflix`, the `Run` value `KS StreamFlix` | It stays on. It names the program's file, so it works again once the new app has been opened |
| Discovery | `KS-STREAMFLIX-WHO-IS-THERE/1` on port 8742 (8752) | Older clients find the server, and new clients an older one |
| API headers, pairing links, the server certificate's name | unchanged | Older clients and servers |
| The server program's description `Griha Hub, a home media server` | unchanged | Windows names its own firewall rules by it, and the installer finds them by it |
| The firewall rule the dashboard adds | `KS StreamFlix (home network)` | It is found by its name |
| Release files, issue prefix, `STREAMFLIX_*` variables | `ks-streamflix-…`, `SF` | Installed copies take their update by the file's name |

# Updating

- **By hand, once:** the KS StreamFlix versions look for updates at the repository's old address.
- **macOS:** the new app stands beside the old one, as its file has another name. Open the new one, then delete the old one from Applications.
- **Windows:** the installers remove the old program, found by the UpgradeCode and not by its name, and the server's removes its firewall rules. The program's folder is new (`Griha Hub Server`, `Griha Hub Client`).
- **The release checks** compare a file's name with the previous release's. `renamed-from` in `release.yml` covers the server and Android. ks-utility refuses it for the desktop client (`desktop-apps.mjs`: the former app only); that does no harm while `kslabs-apps/griha-hub` has no release, as the first one has nothing to compare with. If a release with the client under another name comes first, ks-utility must allow it.
- **Not tested yet:** the upgrade from an installed KS StreamFlix on a real Windows computer, server and client.
