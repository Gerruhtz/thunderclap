# Thunderclap

An emulation-focused home launcher for the AYN Thor.

The second screen belongs to you: apps that use both screens get both, and
otherwise you can run a second app there.

## Status

Very early. The current build is a hardware probe, not a usable launcher. It
answers three questions about the Thor:

1. Can Thunderclap be the home app on both screens?
2. Can any app be launched on the second screen, and does it stay there?
3. Does touching the second screen take controller input away from the first?

## Getting a build

GitHub Actions builds an APK for every push. Open the latest run under
**Actions** and download the `thunderclap-debug` artifact (a zip containing the
APK; requires a GitHub login).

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
