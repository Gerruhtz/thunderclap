# Thunderclap

An emulation-focused home launcher for the AYN Thor.

The second screen belongs to you: apps that use both screens get both, and
otherwise you can run a second app there.

## Status

Early, but usable. Thunderclap finds the games in your ROM folders, groups them
per console and starts them in the emulators you have installed. Browse with tabs
on the top screen or tiles on the bottom one.

Optional, with your own accounts:

- [RomM](https://romm.app): browse, download and move games, and sync saves
- [RetroAchievements](https://retroachievements.org): see your achievements
- [SteamGridDB](https://www.steamgriddb.com): more artwork

Other artwork comes from [libretro's thumbnail
library](https://thumbnails.libretro.com), and descriptions RomM doesn't have come
from [Wikipedia](https://en.wikipedia.org). Both are sent the names of your games.
See [REQUIREMENTS.md](REQUIREMENTS.md) for what is planned.

## Getting a build

GitHub Actions builds every push. The latest build of `main` is always the
[`dev` pre-release](https://github.com/Gerruhtz/thunderclap/releases/tag/dev).

Debug builds are signed with the key in `app/debug.keystore`, which is public so
that builds from any machine can update each other. It proves nothing about who
made a build. Release builds will use a separate, private key.

## Building locally

Needs JDK 21 and the Android SDK.

```
./gradlew assembleDebug
```

## License

[GPL-3.0](LICENSE)

Thunderclap is an independent project, not affiliated with AYN.
