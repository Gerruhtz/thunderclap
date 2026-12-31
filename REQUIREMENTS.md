# Requirements

A living list of what Thunderclap should do. Nothing here is assigned to a
version yet.

## Foundation

- Thunderclap is a home launcher for the AYN Thor, on both screens.
- The user decides what the second screen does. Apps that use both screens get
  both; otherwise a second app can run there.
- The physical controls go to the last touched screen, unless the user turns on
  AYN's focus lock with its Quick Settings tile. Android doesn't let Thunderclap
  change that setting, only read it.
- Two layouts, chosen in Settings: browse on top with a companion screen below
  (like NeoStation, the default), or browse on the bottom with a large preview on
  top (like Cocoon). Both have our own design and artwork.
- Light, dark and OLED (pure black) mode.

## Features

### Look and Feel
- Option 1:
  - Tabbed layout (Games, Android Apps, RetroAchievements, RomM library, Settings )
  - Navigation on top screen
- Option 2:
  - Tiles on bottom screen
  - Hero Art on top screen per game or console

### ROM discovery and smart folders

- The user picks one or more ROM folders.
- Consoles are recognized by the usual folder names (`snes`, `gba`), with file
  extensions as a fallback.
- Group them automatically into a smart folder per console.

### Emulators

- No emulator is special. RetroArch is one option among many, next to
  standalone emulators and apps like PokeDaisy.
- Each console has a list of emulators that can run it. Only installed ones are
  offered.
- A dedicated emulator is the default over RetroArch. The user can choose another
  per console or per game.

### Metadata and artwork

- Scrape game metadata.
- Scrape artwork, including hero art.
- Must work without a RomM server. When one is connected, its artwork and
  metadata come first and other sources only fill the gaps.
- Sources, in order: RomM, SteamGridDB (own free key), libretro (no account).
- Optional jingles for the selected game, downloaded from Cocoon Community
  Jingles. Never bundled, as they are not ours to pass on.

### RomM integration

- Optional: everything else works without it.
- Connect to the user's [RomM](https://romm.app) server.
- Browse the library and download games.
- Show whether a game on the device came from RomM or was added manually.
- Free up space: delete a game that RomM has, or upload it to RomM first. Never
  delete one before checking that RomM has an exact copy.
- Sync saves and save states, without ever silently losing progress when two
  devices have changed the same save.

### RetroAchievements integration

- Connect to the user's [RetroAchievements](https://retroachievements.org)
  account.

### Offline RetroAchievements proxy

- Achievements keep working without a connection, using
  [RAOfflineProxy](https://github.com/misantronic/RAOfflineProxy) as a separate
  app that Thunderclap controls through its API.
- Start and stop it, and show queued unlocks, from within Thunderclap.
- Help the user install it if it's missing.
- Casual mode only. RetroAchievements has no fully offline mode itself, and the
  existing proxy rejects hardcore unlocks.

Findings (2026-12-31):

- RAOfflineProxy queues unlocks and submits them once back online. It is GPL-3.0, like Thunderclap, and says RetroAchievements
  staff approved its technique.
- It supports RetroArch, Dolphin, PPSSPP, ARMSX2, Flycast, PokeDaisy and more.
  Some emulators accept the proxy address by broadcast. RetroArch and Dolphin
  need their config files edited, which newer Android versions make difficult.
- Its API lets other apps start, stop and monitor it, once the user grants
  permission.
- Unlock times can be backdated by at most 14 days, according to its docs.

## Open questions

- **Smart folders:** only per console, or also favorites, recently played and
  custom rules?
- **RomM:** how are save conflicts resolved, and which emulators' saves and
  states can we reach?
- **RetroAchievements:** what do we show, and on which screen?
