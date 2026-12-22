---
type: Specification
title: Viewing profiles
description: "Phase 2, build flag B: users are viewing profiles with the same IDs; a paired device chooses one it may use, with an optional PIN, and the server authorises every request by device and profile."
tags: [profiles, security, phase-2, flag-b]
---

# Viewing profiles

First item of [train 2B](plan-phase2.md), behind `Trains.B` (`-Pstreamflix.trains=B`, off by default; `UsersPlugin(profiles = …)` and `AppViewModel(trainB = …)` take it as a default). With the flag off nothing changes.

## Rules

- The users **are** the profiles, with the same IDs: watch progress, continue watching, libraries and age limits stay attached. Nothing is copied, so there is no migration step that can fail or repeat.
- A device may use the profile it was paired for (always) and those the administrator ticks for it. A migrated or newly paired device therefore starts with that one only.
- The administrator is the owner on the server computer (dashboard token): only there are profiles added, renamed, limited, given PINs or removed, and devices allowed more. The owner is also a profile; on a device it is never the administrator.
- A device chooses a profile and gets a random profile session (kept in memory, hashed): it ends after 30 minutes without a request, after 24 hours, on choosing again, on a restart, on revocation, on removal, and when the administrator changes the profile's PIN or takes it from the device. Ending it closes the device's streams.
- Every device request needs the credential and `X-StreamFlix-Profile`; without a live session it answers 403 `profiles.error.select`. Library access and age limits are the core's access rule for that profile. Stream links and conversions name the profile and work only while its session lives.
- PIN: optional, 4 to 8 digits, PBKDF2 hash only. A profile the device may not use is refused before the PIN is read. Five wrong tries lock the profile for 5 minutes, doubling to at most 1 hour; counted before checking and kept across restarts; a right PIN or a new one clears it.
- Removing the profile a device was paired for revokes that device, as before.

## "Who's watching?"

Circles in a row, centred, wrapping when the screen is narrow (owner, 2026-12-22). Sizes are dp; the TV numbers of the decision are pixels of a 1080p screen (960×540 dp at density 2), so halved.

| Screen | Avatar | Selected (ring and check badge) |
|---|---|---|
| Google TV | 85 (170 px), grows with the screen's width | 100 (200 px) |
| Tablet and desktop (600 dp and wider) | 140 | 160 |
| Phone | 96, three in a row (smaller on the narrowest) | 108 |

- Selected: on a TV the circle the remote is on; elsewhere the one under the keyboard or pointer, else the profile used last.
- Under each: the shown name, then the Sanskrit name (`displayNames["sa"]`) as a small second line when it differs, then a label: Owner, Kids, PIN.
- An **Add** circle comes last, only when the profile in use (else the last one used) is the owner; it opens the note that says profiles are managed on the server computer. Right after pairing, before any profile was used, there is none.
- Arrow keys move between the circles; OK or Enter chooses.
- Uploaded pictures and built-in avatars are both circles.

## API

`/api/v1/plugins/users/profiles` (absent without the flag: 404, and the apps go straight home): `GET` the device's profiles; `POST {id}/session`; `DELETE session`; `PUT {id}` (LAN-only, active owner profile session, gated by the owner's PIN with rate limiting when set; never exposed via `openToRemote`, so remote internet devices remain read-only). Administrator: `PUT {id}/pin`, `PUT devices/{id}`.

## Data

Only `plugins/users/profiles.json` is new (PINs, further profiles per device, and the [device permissions](device-permissions.md)), owner-readable, replaced atomically. Entries carry the user's or device's creation time, so a reused ID inherits nothing. A build without the flag never reads it; the core's schema is unchanged. If it cannot be read, no profile opens until the administrator saves again, and the file is set aside.

## Apps

After pairing and at every start a paired app asks "Who's watching?", the focus on the last profile; Home and Settings switch. Another viewer than last time clears the remembered focus and the TV's Watch Next entries.

## Limits

- A build without the flag ignores PINs and further profiles: each device is its paired user again.
- Apps without profiles are refused by a server with them (generic error).
- A profile added with flag B has an unknown random password: no browser sign-in. Existing passwords stay and still sign in on the server computer; the dashboard hides password fields.
- [Device names and permissions](device-permissions.md) and [QR pairing](qr-pairing.md) are built.

## Dashboard pages (D73)

Approved by the owner on 2026-12-22.

- **Dashboard** (`/`): one box per section, with an icon and a heading: Appearance (Language and Theme drop-downs; the header has no language links), Server (name; network and remote access), Linked devices (one row per device with its person, the pages a plugin adds for a device (`addDevicePage`, such as offline downloads) and Revoke; "Pair a new device for [profile] Pair" last), Backup and reset (only with the `backup` plugin: its page, and "Choose what to clear", a `GET` of `/plugins/backup/clear?what=devices|profiles|server` that shows what would go), Libraries (tiles), More settings (the other plugins' pages).
- **Profiles** (`/plugins/users`): circular pictures in a row (140 px; 96 px on a narrow screen) with Owner, Kids and PIN labels and an "Add" circle last. "Edit profiles" (`?edit=1`) makes each open its form (`?profile=<id>`; `?add=1` is a new one). The paired devices' settings are below.
- **Profile form:** one box, one Save, sent as `multipart/form-data` to `add` or `update`: picture (upload, or a built-in avatar or initials from a drop-down), name, Hindi and Sanskrit names, age limit (12 or less is labelled Kids), unrated videos, libraries (buttons), PIN, Delete profile. Everything, the picture included, is checked before anything changes.
- **Security:** as before, the administrator on the server computer only, this server's Origin and the CSRF token, which must precede the file; the picture is read only up to 5 MB, validated, cut to its middle square (shown round), re-encoded without metadata and stored only on the server. The page previews the circle on a canvas, loading no address.
- **Screenshots** from a seeded test server (`DashboardPagesTest` saves the pages to `shared/plugins/users/build/dashboard-pages/`) are in [d73-screenshots](d73-screenshots/).
