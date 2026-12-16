---
type: Policy
title: Names
description: The app is called Griha Hub (its server Griha Hub Server) since 2026-12-16; what people see has the new name, and everything an installed copy is found by keeps the first one, KS StreamFlix.
tags: [names, identity, upgrade, dev-variant]
---

# Names

The owner renamed KS StreamFlix to **Griha Hub** on 2026-12-16. This replaces the name planned in [KS HomeHub](plan-homehub.md). Older specs, the plans and the [issues](issues.md) keep the name of their time.

| People see | Name | DEV |
|---|---|---|
| Phone, Google TV, desktop client | Griha Hub | Griha Hub DEV |
| Server app | Griha Hub Server | Griha Hub Server DEV |
| Windows Start menu folder | KS Labs | KS Labs |

The name is written in Latin letters in Hindi too.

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
| The firewall rule the dashboard adds | `KS StreamFlix (home network)` | It is found by its name |
| Release files, issue prefix, `STREAMFLIX_*` variables | `ks-streamflix-…`, `SF` | Installed copies take their update by the file's name |

# Updating

- **By hand, once:** the KS StreamFlix versions look for updates at the repository's old address.
- **macOS:** the new app stands beside the old one, as its file has another name. Open the new one, then delete the old one from Applications.
- **Windows:** the installer removes the old program and its firewall rules. The program's folder is new (`Griha Hub Server`, `Griha Hub Client`).
- **Not tested yet:** the upgrade from an installed KS StreamFlix on a real Windows computer.
