package io.github.gerruhtz.thunderclap

import android.app.Activity
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract

/** A game file in both forms emulators ask for. [path] is null if it has no plain path. */
class GameFile(val uri: Uri, val path: String?)

/** One way to run games. [packages] lists the variants of the app, best first. */
class Emulator(
    val id: String,
    val name: String,
    private val packages: List<String>,
    val consoles: Set<String>,
    /** Extra launch flags, on top of the ones every game gets. */
    private val flags: Int = 0,
    /** Whether it may quit instead of switching games, so it has to be started again. */
    val quitsWhenSwitching: Boolean = false,
    private val intent: (pkg: String, file: GameFile) -> Intent?,
) {
    fun installedPackage(context: Context): String? = packages.firstOrNull { pkg ->
        try {
            context.packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0)).enabled
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun launchIntent(pkg: String, file: GameFile): Intent? = intent(pkg, file)
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or flags)
}

/** Opens the file itself, which most emulators support. */
private fun viewer(id: String, name: String, pkg: String, activity: String, vararg consoles: String) =
    Emulator(id, name, listOf(pkg), consoles.toSet()) { installed, file ->
        Intent(Intent.ACTION_VIEW, file.uri).setComponent(ComponentName(installed, activity))
    }

private fun retroArch(core: String, coreName: String, vararg consoles: String) =
    Emulator(
        id = "retroarch-$core",
        name = "RetroArch ($coreName)",
        packages = listOf("com.retroarch.aarch64", "com.retroarch", "com.retroarch.ra32"),
        consoles = consoles.toSet(),
        quitsWhenSwitching = true,
    ) { pkg, file ->
        file.path?.let { path ->
            Intent(Intent.ACTION_MAIN)
                .setComponent(ComponentName(pkg, "com.retroarch.browser.retroactivity.RetroActivityFuture"))
                .putExtra("ROM", path)
                .putExtra("LIBRETRO", "/data/data/$pkg/cores/${core}_libretro_android.so")
                .putExtra("CONFIGFILE", "/storage/emulated/0/Android/data/$pkg/files/retroarch.cfg")
                .putExtra("DATADIR", "/data/data/$pkg")
                .putExtra("SDCARD", "/storage/emulated/0")
                .putExtra("EXTERNAL", "/storage/emulated/0/Android/data/$pkg/files")
        }
    }

/** The consoles of each RetroArch core, by the name of its folder for saves. */
val retroArchCores: Map<String, Set<String>> by lazy {
    emulators.filter { it.id.startsWith("retroarch-") }
        .associate { it.name.substringAfter('(').substringBeforeLast(')') to it.consoles }
}

/** For each console, the first installed one is the default. */
val emulators = listOf(
    Emulator("melonds", "melonDS", listOf("me.magnum.melonds"), setOf("nds")) { pkg, file ->
        Intent("me.magnum.melonds.LAUNCH_ROM")
            .setComponent(ComponentName(pkg, "me.magnum.melonds.ui.emulator.EmulatorActivity"))
            .putExtra("uri", file.uri.toString())
    },
    viewer("azahar", "Azahar", "org.azahar_emu.azahar", "org.citra.citra_emu.activities.EmulationActivity", "n3ds"),
    Emulator(
        id = "dolphin",
        name = "Dolphin",
        packages = listOf("org.dolphinemu.dolphinemu"),
        consoles = setOf("gc", "wii"),
        // Dolphin only looks for a game to start when its main screen is created.
        flags = Intent.FLAG_ACTIVITY_CLEAR_TASK,
    ) { pkg, file ->
        Intent(Intent.ACTION_MAIN)
            .setComponent(ComponentName(pkg, "org.dolphinemu.dolphinemu.ui.main.MainActivity"))
            .putExtra("AutoStartFile", file.uri.toString())
    },
    viewer("ppsspp", "PPSSPP", "org.ppsspp.ppsspp", "org.ppsspp.ppsspp.PpssppActivity", "psp"),
    viewer("armsx2", "ARMSX2", "com.armsx2", "com.armsx2.MainActivity", "ps2"),
    viewer("armsx1", "ARMSX1", "com.nanodata.armsx", "com.armsx2.Main", "psx"),
    Emulator("peanuts", "Peanuts Native", listOf("dev.nxnative.android.peanuts"), setOf("switch")) { pkg, file ->
        file.path?.let { path ->
            Intent(Intent.ACTION_VIEW)
                .setComponent(ComponentName(pkg, "dev.peanuts.launch.LaunchActivity"))
                .putExtra("game", path)
        }
    },
    retroArch("fceumm", "FCEUmm", "nes"),
    retroArch("snes9x", "Snes9x", "snes"),
    retroArch("mupen64plus_next_gles3", "Mupen64Plus-Next", "n64"),
    retroArch("gambatte", "Gambatte", "gb", "gbc"),
    retroArch("mgba", "mGBA", "gba", "gb", "gbc"),
    retroArch("genesis_plus_gx", "Genesis Plus GX", "megadrive", "mastersystem", "gamegear"),
    retroArch("pcsx_rearmed", "PCSX ReARMed", "psx"),
    retroArch("melondsds", "melonDS DS", "nds"),
    retroArch("ppsspp", "PPSSPP", "psp"),
    viewer("pokedaisy", "PokeDaisy", "com.pokedaisy.app", "com.pokedaisy.app.LibraryActivity", "gb", "gbc", "gba", "nds", "n3ds"),
)

fun installedEmulators(context: Context, consoleId: String): List<Emulator> =
    emulators.filter { consoleId in it.consoles && it.installedPackage(context) != null }

/** Turns "primary:ROM/game.zip" or "7F3F-3111:ROM/game.zip" into a plain path. */
private fun pathOf(uri: Uri): String? {
    if (uri.authority != "com.android.externalstorage.documents") return null
    val (volume, path) = DocumentsContract.getDocumentId(uri).split(':', limit = 2).takeIf { it.size == 2 } ?: return null
    return if (volume == "primary") "/storage/emulated/0/$path" else "/storage/$volume/$path"
}

private fun parentOf(uri: Uri): Uri =
    DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getDocumentId(uri).substringBeforeLast('/'))

/** Starts [game] on the main screen. Returns what went wrong, or null. */
fun launchGame(activity: Activity, game: Game, emulator: Emulator): String? {
    val pkg = emulator.installedPackage(activity) ?: return "${emulator.name} is not installed"
    val uri = Uri.parse(game.uri)
    val intent = emulator.launchIntent(pkg, GameFile(uri, pathOf(uri)))
        ?: return "${emulator.name} can't open files from this storage"
    val options = ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle()

    try {
        (listOf(game.uri) + game.related).forEach {
            activity.grantUriPermission(pkg, Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (game.related.isNotEmpty()) {
            // Emulators find the tracks of a multi-file game by listing its folder.
            activity.grantUriPermission(
                pkg,
                parentOf(uri),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
            )
        }
        try {
            activity.startActivity(intent, options)
        } catch (e: ActivityNotFoundException) {
            // Some emulators only accept a file together with its type.
            if (intent.data == null) throw e
            ProbeLog.add("${emulator.name} refused the file without a type, retrying with one")
            intent.setDataAndType(uri, activity.contentResolver.getType(uri))
            activity.startActivity(intent, options)
        }
    } catch (e: ActivityNotFoundException) {
        ProbeLog.add("Launch failed: ${e.message}")
        return "${emulator.name} would not open this game"
    } catch (e: SecurityException) {
        ProbeLog.add("Launch refused: ${e.message}")
        return "Thunderclap no longer has access to this game. Add the ROM folder again."
    }
    ProbeLog.add("Started ${game.fileName} in ${emulator.name}")
    return null
}
