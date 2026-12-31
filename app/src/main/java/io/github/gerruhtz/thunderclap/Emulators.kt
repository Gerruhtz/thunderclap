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
import java.io.IOException

/** A game file in both forms emulators ask for. [path] is null if it has no plain path. */
class GameFile(val uri: Uri, val path: String?, private val read: () -> String?) {
    /** What is in the file, for the tiny ones that only name an installed game. */
    val text: String? by lazy(read)
}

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
    /** Whether Android would bring back the last game instead of handing it the next one. */
    val keepsLastGame: Boolean = false,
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

/** Starts again with the new game, for emulators that otherwise go on with the last one. */
private const val AFRESH = Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP

/**
 * An app of its own. [variants] has the activity to open for each package, best first.
 * [fill] adds the game to the intent, or returns false if it can't. How each one wants its
 * game comes from ES-DE's emulator list, except for those we found out ourselves.
 */
private fun standalone(
    id: String,
    name: String,
    consoles: String,
    vararg variants: Pair<String, String>,
    action: String? = null,
    flags: Int = 0,
    keepsLastGame: Boolean = false,
    fill: Intent.(GameFile) -> Boolean,
): Emulator {
    val activities = variants.toMap()
    return Emulator(id, name, variants.map { it.first }, consoles.split(' ').toSet(), flags, keepsLastGame = keepsLastGame) { pkg, file ->
        Intent(action).setComponent(ComponentName(pkg, activities.getValue(pkg))).takeIf { it.fill(file) }
    }
}

/** Opens the file itself, which most emulators support. */
private fun viewer(
    id: String,
    name: String,
    consoles: String,
    vararg variants: Pair<String, String>,
    action: String? = Intent.ACTION_VIEW,
    flags: Int = 0,
) = standalone(id, name, consoles, *variants, action = action, flags = flags) { file ->
    data = file.uri
    true
}

/** Gets the file's address in the extra [key]. */
private fun byExtra(
    id: String,
    name: String,
    consoles: String,
    key: String,
    vararg variants: Pair<String, String>,
    action: String? = null,
    flags: Int = 0,
    keepsLastGame: Boolean = false,
) = standalone(id, name, consoles, *variants, action = action, flags = flags, keepsLastGame = keepsLastGame) { file ->
    putExtra(key, file.uri.toString())
    true
}

/** Gets the plain path in the extra [key]. */
private fun byPath(
    id: String,
    name: String,
    consoles: String,
    key: String,
    vararg variants: Pair<String, String>,
    action: String? = null,
    flags: Int = 0,
    keepsLastGame: Boolean = false,
) = standalone(id, name, consoles, *variants, action = action, flags = flags, keepsLastGame = keepsLastGame) { file ->
    if (file.path != null) putExtra(key, file.path)
    file.path != null
}

/** The ".emu" family, which all work the same. */
private fun explusAlpha(name: String, app: String, consoles: String) =
    viewer(app.lowercase(), name, consoles, "com.$app" to "com.imagine.BaseActivity", action = null)

/** Vita games are installed in the emulator, so the file only has the number of the game. */
private fun vita(id: String, name: String, vararg variants: Pair<String, String>) = standalone(id, name, "psvita", *variants, keepsLastGame = true) { file ->
    val title = file.text?.trim()?.takeIf { it.isNotEmpty() }
    putExtra("AppStartParameters", arrayOf("-r", title))
    title != null
}

private const val MELONDS = "me.magnum.melonds.ui.emulator.EmulatorActivity"
private const val CITRA = "org.citra.citra_emu.activities.EmulationActivity"
private const val YUZU = "org.yuzu.yuzu_emu.activities.EmulationActivity"
private const val AETHERSX2 = "xyz.aethersx2.android.EmulationActivity"
private const val DOLPHIN = "org.dolphinemu.dolphinemu.ui.main.MainActivity"
private const val MUPEN = "paulscode.android.mupen64plusae.SplashActivity"
/** What Yuzu and its successors listen to. */
private const val YUZU_ACTION = "android.nfc.action.TECH_DISCOVERED"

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
    // Nintendo DS and 3DS
    byExtra("melonds", "melonDS", "nds", "uri", "me.magnum.melonds" to MELONDS, action = "me.magnum.melonds.LAUNCH_ROM"),
    byExtra("melonds-nightly", "melonDS Nightly", "nds", "uri", "me.magnum.melonds.nightly" to MELONDS, action = "me.magnum.melonds.nightly.LAUNCH_ROM"),
    byExtra("watermelonds", "WatermelonDS", "nds", "uri", "me.magnum.melondualds" to MELONDS, action = "me.magnum.melonds.LAUNCH_ROM"),
    viewer("drastic", "DraStic", "nds", "com.dsemu.drastic" to "com.dsemu.drastic.DraSticActivity", action = null, flags = AFRESH),
    byPath("noods", "NooDS", "nds gba", "LaunchPath", "com.hydra.noods" to "com.hydra.noods.FileBrowser", flags = AFRESH),
    viewer("azahar", "Azahar", "n3ds", "org.azahar_emu.azahar" to CITRA),
    viewer("azaharplus", "AzaharPlus", "n3ds", "io.github.azaharplus.android" to CITRA, action = null, flags = AFRESH),
    viewer("lime3ds", "Lime3DS", "n3ds", "io.github.lime3ds.android" to CITRA, action = null, flags = AFRESH),
    viewer("mandarine", "Mandarine", "n3ds", "io.github.mandarine3ds.mandarine" to "io.github.mandarine3ds.mandarine.activities.EmulationActivity", action = null, flags = AFRESH),
    viewer("citra", "Citra", "n3ds", "org.citra.citra_emu" to CITRA, "org.citra.citra_emu.canary" to CITRA, action = null, flags = AFRESH),
    byPath("citra-mmj", "Citra MMJ", "n3ds", "GamePath", "org.citra.emu" to "org.citra.emu.ui.EmulationActivity", keepsLastGame = true),

    // GameCube, Wii, Wii U and Switch
    // Dolphin only looks for a game to start when its main screen is created.
    byExtra("dolphin", "Dolphin", "gc wii", "AutoStartFile", "org.dolphinemu.dolphinemu" to DOLPHIN, action = Intent.ACTION_MAIN, flags = Intent.FLAG_ACTIVITY_CLEAR_TASK),
    byExtra("dolphin-mmjr2", "Dolphin MMJR2", "gc wii", "AutoStartFile", "org.dolphinemu.mmjr" to DOLPHIN, action = Intent.ACTION_VIEW, flags = Intent.FLAG_ACTIVITY_CLEAR_TASK),
    byExtra("dolphin-mmjr", "Dolphin MMJR", "gc wii", "AutoStartFile", "org.mm.jr" to DOLPHIN, action = Intent.ACTION_VIEW, flags = Intent.FLAG_ACTIVITY_CLEAR_TASK),
    viewer(
        "cemu", "Cemu", "wiiu",
        "info.cemu.cemu" to "info.cemu.cemu.emulation.EmulationActivity",
        "info.cemu.Cemu" to "info.cemu.Cemu.emulation.EmulationActivity",
        action = null,
    ),
    byPath("peanuts", "Peanuts Native", "switch", "game", "dev.nxnative.android.peanuts" to "dev.peanuts.launch.LaunchActivity", action = Intent.ACTION_VIEW),
    viewer(
        "eden", "Eden", "switch",
        "dev.eden.eden_emulator" to YUZU, "dev.legacy.eden_emulator" to YUZU, "com.miHoYo.Yuanshen" to YUZU,
        action = YUZU_ACTION,
    ),
    viewer(
        "eden-nightly", "Eden Nightly", "switch",
        "dev.eden.eden_emulator.nightly" to YUZU, "dev.legacy.eden_emulator.nightly" to YUZU, "com.miHoYo.Yuanshen.nightly" to YUZU,
        action = YUZU_ACTION,
    ),
    byExtra("kenji-nx", "Kenji-NX", "switch", "bootPath", "org.kenjinx.android" to "org.kenjinx.android.MainActivity", action = "org.kenjinx.android.LAUNCH_GAME", keepsLastGame = true),

    // PlayStation
    viewer("armsx1", "ARMSX1", "psx", "com.nanodata.armsx" to "com.armsx2.Main"),
    standalone(
        "duckstation", "DuckStation", "psx",
        "com.github.stenzek.duckstation" to "com.github.stenzek.duckstation.EmulationActivity",
        flags = AFRESH,
    ) { file ->
        putExtra("bootPath", file.uri.toString())
        putExtra("resumeState", false)
        true
    },
    byPath("epsxe", "ePSXe", "psx", "com.epsxe.ePSXe.isoName", "com.epsxe.ePSXe" to "com.epsxe.ePSXe.ePSXe", action = Intent.ACTION_MAIN, keepsLastGame = true),
    viewer(
        "armsx2", "ARMSX2", "ps2",
        "com.armsx2" to "com.armsx2.MainActivity",
        "come.nanodata.armsx2" to "com.armsx2.MainActivity",
        "com.armsx2.nightly" to "com.armsx2.MainActivity",
    ),
    byExtra(
        "nethersx2", "NetherSX2", "ps2", "bootPath",
        "xyz.aethersx2.android" to AETHERSX2, "xyz.aethersx2.tturnip" to AETHERSX2, "xyz.aethersx2.cturnip" to AETHERSX2,
        action = Intent.ACTION_MAIN, flags = AFRESH,
    ),
    viewer("emucorex", "EmuCoreX", "ps2", "com.sbro.emucorex" to "com.sbro.emucorex.MainActivity", flags = Intent.FLAG_ACTIVITY_CLEAR_TASK),
    viewer("play", "Play!", "ps2", "com.virtualapplications.play" to "com.virtualapplications.play.MainActivity"),
    viewer(
        "ppsspp", "PPSSPP", "psp",
        "org.ppsspp.ppssppgold" to "org.ppsspp.ppsspp.PpssppActivity",
        "org.ppsspp.ppsspp" to "org.ppsspp.ppsspp.PpssppActivity",
    ),
    vita(
        "vita3k", "Vita3K",
        "org.vita3k.emulator" to "org.vita3k.emulator.Emulator",
        "org.vita3k.emulator.ikhoeyZX" to "org.vita3k.emulator.Emulator",
    ),
    vita("emucorev", "EmuCoreV", "com.sbro.emucorev" to "com.sbro.emucorev.core.vita.Emulator"),

    // Sega
    viewer("flycast", "Flycast", "dreamcast", "com.flycast.emulator" to "com.flycast.emulator.MainActivity"),
    viewer("redream", "Redream", "dreamcast", "io.recompiled.redream" to "io.recompiled.redream.MainActivity"),
    byExtra(
        "yabasanshiro", "Yaba Sanshiro 2", "saturn", "org.uoyabause.android.FileNameUri",
        "org.devmiyax.yabasanshioro2.pro" to "org.uoyabause.android.Yabause",
        "org.devmiyax.yabasanshioro2" to "org.uoyabause.android.Yabause",
        action = Intent.ACTION_VIEW, flags = AFRESH,
    ),
    byExtra(
        "pizza-boy-sc", "Pizza Boy SC", "megadrive mastersystem gamegear segacd", "rom_uri",
        "it.dbtecno.pizzaboyscpro" to "it.dbtecno.pizzaboyscpro.MainActivity",
        "it.dbtecno.pizzaboyscbasic" to "it.dbtecno.pizzaboyscbasic.MainActivity",
        flags = AFRESH,
    ),

    // Other Nintendo
    viewer(
        "m64plus-fz", "M64Plus FZ", "n64",
        "org.mupen64plusae.v3.fzurita.pro" to MUPEN, "org.mupen64plusae.v3.fzurita" to MUPEN, "org.mupen64plusae.v3.fzurita.amazon" to MUPEN,
    ),
    viewer("mupen64plus-ae", "Mupen64Plus AE", "n64", "org.mupen64plusae.v3.alpha" to MUPEN),
    byExtra(
        "pizza-boy-gba", "Pizza Boy GBA", "gba", "rom_uri",
        "it.dbtecno.pizzaboygbapro" to "it.dbtecno.pizzaboygbapro.MainActivity",
        "it.dbtecno.pizzaboygba" to "it.dbtecno.pizzaboygba.MainActivity",
        flags = AFRESH,
    ),
    byExtra(
        "pizza-boy-gbc", "Pizza Boy GBC", "gb gbc", "rom_uri",
        "it.dbtecno.pizzaboypro" to "it.dbtecno.pizzaboypro.MainActivity",
        "it.dbtecno.pizzaboy" to "it.dbtecno.pizzaboy.MainActivity",
        flags = AFRESH,
    ),
    viewer("my-boy", "My Boy!", "gba", "com.fastemulator.gba" to "com.fastemulator.gba.EmulatorActivity"),
    viewer("my-oldboy", "My OldBoy!", "gb gbc", "com.fastemulator.gbc" to "com.fastemulator.gbc.EmulatorActivity"),
    viewer("linkboy", "Linkboy", "gb gbc gba", "com.pixelrespawn.linkboy" to "com.pixelrespawn.linkboy.EmulatorActivity"),

    explusAlpha("NES.emu", "explusalpha.NesEmu", "nes"),
    explusAlpha("Snes9x EX+", "explusalpha.Snes9xPlus", "snes"),
    explusAlpha("GBC.emu", "explusalpha.GbcEmu", "gb gbc"),
    explusAlpha("GBA.emu", "explusalpha.GbaEmu", "gba"),
    explusAlpha("MD.emu", "explusalpha.MdEmu", "megadrive mastersystem segacd"),
    explusAlpha("Saturn.emu", "explusalpha.SaturnEmu", "saturn"),
    explusAlpha("NEO.emu", "explusalpha.NeoEmu", "neogeo"),
    explusAlpha("NGP.emu", "explusalpha.NgpEmu", "ngp ngpc"),
    explusAlpha("PCE.emu", "PceEmu", "pcengine"),
    explusAlpha("Swan.emu", "explusalpha.SwanEmu", "wonderswan wonderswancolor"),
    explusAlpha("2600.emu", "explusalpha.A2600Emu", "atari2600"),
    explusAlpha("Lynx.emu", "explusalpha.LynxEmu", "atarilynx"),

    // The names are those of RetroArch's folders for saves.
    retroArch("fceumm", "FCEUmm", "nes"),
    retroArch("nestopia", "Nestopia", "nes"),
    retroArch("snes9x", "Snes9x", "snes"),
    retroArch("mupen64plus_next_gles3", "Mupen64Plus-Next", "n64"),
    retroArch("gambatte", "Gambatte", "gb", "gbc"),
    retroArch("mgba", "mGBA", "gba", "gb", "gbc"),
    retroArch("mednafen_vb", "Beetle VB", "virtualboy"),
    retroArch("genesis_plus_gx", "Genesis Plus GX", "megadrive", "mastersystem", "gamegear", "segacd"),
    retroArch("picodrive", "PicoDrive", "sega32x", "megadrive", "segacd"),
    retroArch("mednafen_saturn", "Beetle Saturn", "saturn"),
    retroArch("yabasanshiro", "YabaSanshiro", "saturn"),
    retroArch("flycast", "Flycast", "dreamcast"),
    retroArch("pcsx_rearmed", "PCSX-ReARMed", "psx"),
    retroArch("swanstation", "SwanStation", "psx"),
    retroArch("melondsds", "melonDS DS", "nds"),
    retroArch("ppsspp", "PPSSPP", "psp"),
    retroArch("fbneo", "FinalBurn Neo", "arcade", "neogeo"),
    retroArch("mame2003_plus", "MAME 2003-Plus", "arcade"),
    retroArch("geolith", "Geolith", "neogeo"),
    retroArch("mednafen_ngp", "Beetle NeoPop", "ngp", "ngpc"),
    retroArch("mednafen_pce_fast", "Beetle PCE Fast", "pcengine"),
    retroArch("mednafen_wswan", "Beetle WonderSwan", "wonderswan", "wonderswancolor"),
    retroArch("stella", "Stella", "atari2600"),
    retroArch("handy", "Handy", "atarilynx"),
    viewer("pokedaisy", "PokeDaisy", "gb gbc gba nds n3ds", "com.pokedaisy.app" to "com.pokedaisy.app.LibraryActivity"),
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

/** Not all of it, as this may be a whole disc. */
private fun readStart(context: Context, uri: Uri): String? = try {
    context.contentResolver.openInputStream(uri)?.use { it.readNBytes(64).decodeToString() }
} catch (e: IOException) {
    null
}

/** The last game started in each app, by package. */
private val lastGames = mutableMapOf<String, String>()

/** Starts [game] on the main screen. Returns what went wrong, or null. */
fun launchGame(activity: Activity, game: Game, emulator: Emulator): String? {
    val pkg = emulator.installedPackage(activity) ?: return "${emulator.name} is not installed"
    val uri = Uri.parse(game.uri)
    val intent = emulator.launchIntent(pkg, GameFile(uri, pathOf(uri)) { readStart(activity, uri) })
        ?: return "${emulator.name} can't open this file"
    // The same game again goes on where it was.
    if (emulator.keepsLastGame && lastGames[pkg] != game.uri) intent.addFlags(AFRESH)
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
    lastGames[pkg] = game.uri
    ProbeLog.add("Started ${game.fileName} in ${emulator.name}")
    return null
}
