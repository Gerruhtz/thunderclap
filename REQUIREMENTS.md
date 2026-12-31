# Requirements

A living list of what Thunderclap should do. Nothing here is assigned to a
version yet.

## Foundation

- Thunderclap is a home launcher for the AYN Thor, on both screens.
- The user decides what the second screen does. Apps that use both screens get
  both; otherwise a second app can run there.

## Features

### ROM discovery and smart folders

- The user picks one or more ROM folders.
- Consoles are recognized by the usual folder names (`snes`, `gba`), with file
  extensions as a fallback.
- Group them automatically into a smart folder per console.

### Metadata and artwork

- Scrape game metadata.
- Scrape artwork, including hero art.

### RomM integration

- Connect to the user's [RomM](https://romm.app) server.
- Browse the library and download games.
- Sync saves and save states, without ever silently losing progress when two
  devices have changed the same save.

### RetroAchievements integration

- Connect to the user's [RetroAchievements](https://retroachievements.org)
  account.

### Offline RetroAchievements proxy

- Built into Thunderclap, so achievements keep working without a connection.
- Casual mode only. RetroAchievements has no fully offline mode itself, and the
  existing proxy rejects hardcore unlocks.
- Never lose a queued unlock. Submit them in order once back online.

Findings (2026-12-31):

- [RAOfflineProxy](https://github.com/misantronic/RAOfflineProxy) already does
  this on Android. It is GPL-3.0, like Thunderclap, and says RetroAchievements
  staff approved its technique. We should not assume that covers a new proxy.
- It supports RetroArch, Dolphin, PPSSPP, ARMSX2, Flycast, PokeDaisy and more.
  Some emulators accept the proxy address by broadcast. RetroArch and Dolphin
  need their config files edited, which newer Android versions make difficult.
- PokeDaisy asks RAOfflineProxy's own content provider for the address, so a
  separate built-in proxy would not work with it without changes there.
- It has an API that lets other apps start, stop and monitor it.
- Unlock times can be backdated by at most 14 days, according to its docs.

## Open questions

- **Smart folders:** only per console, or also favorites, recently played and
  custom rules?
- **Scraping:** which sources, and does RomM's metadata take priority when a
  server is connected?
- **RomM:** how are save conflicts resolved, and which emulators' saves and
  states can we reach?
- **RetroAchievements:** what do we show, and on which screen?
- **Offline proxy:** control RAOfflineProxy through its API, or build its code
  into Thunderclap?
- **Controls:** the Thor sends buttons to the last touched screen unless AYN's
  focus lock is on. Thunderclap can read that setting, but Android refuses to let
  it make changes. Is AYN's Quick Settings tile enough, or do we want a helper
  with `adb`-level access?
