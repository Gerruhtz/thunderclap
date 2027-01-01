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
- Two layouts, chosen in Settings: tabs on top with a companion screen below
  (like NeoStation, the default), or tiles on the bottom with a large preview on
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
- Modern glass: frosted panels over the art of the selected game.
- Search by name, on the device and on RomM at once.

### ROM discovery and smart folders

- The user picks one or more ROM folders.
- Consoles are recognized by the usual folder names (`snes`, `gba`), with file
  extensions as a fallback.
- Say which folders were skipped because neither is clear, and let the user choose
  their console.
- Group them automatically into a smart folder per console.
- Find games that were copied or deleted by other means when the user comes back to
  Thunderclap, at most once every two minutes. A folder that can't be read, such as
  one on a memory card that is out, keeps its games.
- Also smart folders for recently played games and favorites, once there are any.

### Emulators

- No emulator is special. RetroArch is one option among many, next to
  standalone emulators and apps like PokeDaisy.
- Each console has a list of emulators that can run it. Only installed ones are
  offered.
- A dedicated emulator is the default over RetroArch. The user can choose another
  per console or per game.
- How to start an emulator comes from ES-DE's list where it has one, not from guesses.

### Metadata and artwork

- Scrape game metadata: description, year, genre, number of players and developer.
- Scrape artwork, including hero art.
- Must work without a RomM server. When one is connected, its artwork and
  metadata come first and other sources only fill the gaps.
- Artwork, in order: RomM, SteamGridDB (own free key), libretro (no account).
- Metadata, in order: RomM, Wikipedia (no account).
- Optional jingles for the selected game, downloaded from Cocoon Community
  Jingles. Never bundled, as they are not ours to pass on.

### RomM integration

- Optional: everything else works without it.
- Connect to the user's [RomM](https://romm.app) server.
- Browse the library and download games.
- Show whether a game on the device came from RomM or was added manually.
- Free up space: delete a game from the device. If RomM doesn't have it, offer to
  upload it first, together with its saves. Check that RomM has an exact copy
  before deleting, unless the user chooses to delete without uploading.
- Sync saves and save states, without ever silently losing progress when two
  devices have changed the same save: then the user chooses. Whatever gets
  replaced on the device can be put back.
- Only saves in folders the user can share with us: RetroArch's, and those of
  emulators that save in a folder of the user's choice. Android closes the
  private folders of melonDS, Dolphin, ARMSX2 and others to us.

### RetroAchievements integration

- Connect to the user's [RetroAchievements](https://retroachievements.org)
  account.
- A tab with the games they played and how far they are, and the achievements of
  any game from its options.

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

- **Smart folders:** also with custom rules?
