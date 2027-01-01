# Thunderclap

[![Build](https://github.com/Gerruhtz/thunderclap/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/Gerruhtz/thunderclap/actions/workflows/build.yml)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)

> **Public beta.** Thunderclap works, but has mostly been tested on one Thor so far.
> Please [report](https://github.com/Gerruhtz/thunderclap/issues) what doesn't work.

An emulation-focused home launcher for the AYN Thor. Your games on one screen,
and the other one stays yours: apps that use both screens get both, and otherwise
you can run a second app there.

| Tabs on the top screen | Tiles on the bottom screen | Light theme |
| --- | --- | --- |
| ![Game list with box art on top, a screenshot of the game below](docs/list.webp) | ![Box art on top, tiles of games below](docs/tiles.webp) | ![Consoles in the light theme](docs/light.webp) |

*Shown with homebrew games. Artwork belongs to their makers.*

## Features

**Library**

- Finds the games in your ROM folders and groups them by console
- Starts them in the emulators you have installed, with a choice per console or
  per game
- Favorites, recently played games, and search
- Artwork, descriptions and optional jingles, downloaded for you

**Made for two screens**

- Two layouts: tabs on the top screen, or tiles on the bottom screen
- Open any app on either screen
- Dark, light and OLED themes

**Optional, with your own accounts**

- [RomM](https://romm.app): browse your server, download and upload games, and
  sync saves and save states
- [RetroAchievements](https://retroachievements.org): your progress and the
  achievements of each game, also offline with
  [RAOfflineProxy](https://github.com/misantronic/RAOfflineProxy)
- [SteamGridDB](https://www.steamgriddb.com): more artwork

## Installation

You need an AYN Thor and at least one [supported emulator](#consoles-and-emulators).
Thunderclap comes without games, firmware or emulators.

With [Obtainium](https://github.com/ImranR98/Obtainium), which also keeps it up to
date:

1. Add `https://github.com/Gerruhtz/thunderclap` as an app. Leave **Include
   prereleases** off, as those are development builds.
2. Install Thunderclap.

Or download `thunderclap.apk` from the
[latest release](https://github.com/Gerruhtz/thunderclap/releases/latest) yourself.
What changed is in the [changelog](CHANGELOG.md).

## Getting started

1. **Make it your home app.** Press Home and choose Thunderclap, or pick it in
   Android's settings under *Apps → Default apps → Home app*. If you use Wayfinder
   for the Home button, open Thunderclap once on each screen, as Wayfinder goes
   back to the last launcher it saw there.
2. **Add your games.** Choose *Add ROM folder* in Settings and pick the folder that
   has a folder for each console. The [folder names](#consoles-and-emulators) that
   most launchers use are recognized.
3. **Choose your emulators.** The first installed one is used. To change that, press
   **Y** on a game.
4. **Connect your accounts**, if you want to, in Settings. To sync saves, also share
   the folder they are in, such as RetroArch's.

## Consoles and emulators

Other usual names work too, such as `genesis` or `Sega Mega Drive` for `megadrive`.
Files with an extension that only one console uses are recognized in any folder. If a
folder is skipped because its name isn't clear, choose its console under *Unknown
folders* in Settings.

| Console | Folder | Standalone emulators | RetroArch cores |
| --- | --- | --- | --- |
| Nintendo Entertainment System | `nes` | NES.emu | FCEUmm, Nestopia |
| Super Nintendo | `snes` | Snes9x EX+ | Snes9x |
| Nintendo 64 | `n64` | M64Plus FZ, Mupen64Plus AE | Mupen64Plus-Next |
| GameCube | `gc` | Dolphin, Dolphin MMJR2, Dolphin MMJR | – |
| Wii | `wii` | Dolphin, Dolphin MMJR2, Dolphin MMJR | – |
| Wii U | `wiiu` | Cemu | – |
| Nintendo Switch | `switch` | Peanuts Native, Eden, Eden Nightly, Kenji-NX | – |
| Game Boy | `gb` | Pizza Boy GBC, My OldBoy!, Linkboy, GBC.emu, PokeDaisy | Gambatte, mGBA |
| Game Boy Color | `gbc` | Pizza Boy GBC, My OldBoy!, Linkboy, GBC.emu, PokeDaisy | Gambatte, mGBA |
| Game Boy Advance | `gba` | NooDS, Pizza Boy GBA, My Boy!, Linkboy, GBA.emu, PokeDaisy | mGBA |
| Nintendo DS | `nds` | melonDS, melonDS Nightly, WatermelonDS, DraStic, NooDS, PokeDaisy | melonDS DS |
| Nintendo 3DS | `n3ds` | Azahar, AzaharPlus, Lime3DS, Mandarine, Citra, Citra MMJ, PokeDaisy | – |
| Virtual Boy | `virtualboy` | – | Beetle VB |
| Mega Drive | `megadrive` | Pizza Boy SC, MD.emu | Genesis Plus GX, PicoDrive |
| Master System | `mastersystem` | Pizza Boy SC, MD.emu | Genesis Plus GX |
| Game Gear | `gamegear` | Pizza Boy SC | Genesis Plus GX |
| Mega-CD | `segacd` | Pizza Boy SC, MD.emu | Genesis Plus GX, PicoDrive |
| 32X | `sega32x` | – | PicoDrive |
| Saturn | `saturn` | Yaba Sanshiro 2, Saturn.emu | Beetle Saturn, YabaSanshiro |
| Dreamcast | `dreamcast` | Flycast, Redream | Flycast |
| PlayStation | `psx` | ARMSX1, DuckStation, ePSXe | PCSX-ReARMed, SwanStation |
| PlayStation 2 | `ps2` | ARMSX2, NetherSX2, EmuCoreX, Play! | – |
| PlayStation Portable | `psp` | PPSSPP | PPSSPP |
| PlayStation Vita | `psvita` | Vita3K, EmuCoreV | – |
| Arcade | `arcade` | – | FinalBurn Neo, MAME 2003-Plus |
| Neo Geo | `neogeo` | NEO.emu | FinalBurn Neo, Geolith |
| Neo Geo Pocket | `ngp` | NGP.emu | Beetle NeoPop |
| Neo Geo Pocket Color | `ngpc` | NGP.emu | Beetle NeoPop |
| PC Engine | `pcengine` | PCE.emu | Beetle PCE Fast |
| WonderSwan | `wonderswan` | Swan.emu | Beetle WonderSwan |
| WonderSwan Color | `wonderswancolor` | Swan.emu | Beetle WonderSwan |
| Atari 2600 | `atari2600` | 2600.emu | Stella |
| Atari Lynx | `atarilynx` | Lynx.emu | Handy |

Good to know:

- **RetroArch** needs the core to be downloaded in RetroArch first.
- **PlayStation Vita** games have to be installed in the emulator. Add a text file
  for each to the `psvita` folder, named after the game, such as `My Game.psvita`,
  with only its title ID in it (like `PCSE00000`).
- **Arcade and Neo Geo** games are listed by their file name, such as `mslug`, so
  most have no artwork or description unless they come from RomM.
- **Saves** can only be synced from folders you can share: RetroArch's, and those of
  emulators that let you choose where they save. Android keeps the private folders
  of other emulators closed.

Not every emulator in this list has been tried with Thunderclap on a Thor yet. If
one doesn't open your game, please
[report it](https://github.com/Gerruhtz/thunderclap/issues).

## Privacy

Thunderclap has no ads, tracking or servers of its own. To find artwork and
descriptions, it sends the names of your games to
[libretro's thumbnail library](https://thumbnails.libretro.com),
[Wikipedia](https://en.wikipedia.org) and Wikidata, and to SteamGridDB if you
connect it. Jingles, if you turn them on, come from
[Cocoon Community Jingles](https://github.com/Flapperultra02/Cocoon-Community-Jingles)
on GitHub. RomM and RetroAchievements are only contacted once you connect them.

## Building

Needs JDK 21 and the Android SDK.

```
./gradlew assembleDebug testDebugUnitTest lintDebug
```

GitHub Actions does the same for every push, and publishes the latest build of
`main` as the [`dev` pre-release](https://github.com/Gerruhtz/thunderclap/releases/tag/dev).
Those development builds install next to the released app. They are signed with
`app/debug.keystore`. That key is public, so that builds from any machine can update
each other, and proves nothing about who made a build.

Releases are built from a version tag and signed with a private key. Its certificate
has this SHA-256 fingerprint:

```
46:0F:D6:CF:C4:FE:42:5A:6F:70:C3:F0:55:97:93:09:B7:B4:51:B7:9A:ED:E5:01:0A:AB:8D:98:42:15:95:DF
```

[REQUIREMENTS.md](REQUIREMENTS.md) describes what Thunderclap should do and why.

## Credits

- [ES-DE](https://es-de.org), whose list of Android emulators showed how to start
  many of them
- [NeoStation](https://neostation.dev) and Cocoon, which
  inspired the two layouts
- libretro, Wikipedia, SteamGridDB and Cocoon Community Jingles, for everything
  around the games

## License

[GPL-3.0](LICENSE). Thunderclap is an independent project, not affiliated with AYN
or the makers of the consoles, emulators and services named here.
