package io.github.gerruhtz.thunderclap

/** A console, and how to recognize its games. [color] is ARGB. */
data class Console(
    val id: String,
    val name: String,
    val short: String,
    val color: Long,
    val folders: Set<String>,
    val extensions: Set<String>,
    /** Its name in libretro's artwork library, if it is in there. */
    val libretro: String? = null,
)

private val archives = setOf("zip", "7z")
private val discs = setOf("cue", "bin", "chd", "m3u", "iso", "img")

/** Extensions used by several consoles, which can't identify one by themselves. */
private val ambiguous = archives + discs

val consoles = listOf(
    Console("nes", "Nintendo Entertainment System", "NES", 0xFFB3312C, setOf("nes", "famicom", "fc"), archives + setOf("nes", "fds"), "Nintendo - Nintendo Entertainment System"),
    Console("snes", "Super Nintendo", "SNES", 0xFF6A5ACD, setOf("snes", "sfc", "superfamicom", "sfam", "supernes"), archives + setOf("sfc", "smc"), "Nintendo - Super Nintendo Entertainment System"),
    Console("n64", "Nintendo 64", "N64", 0xFF1E8E4E, setOf("n64"), archives + setOf("z64", "n64", "v64"), "Nintendo - Nintendo 64"),
    Console("gc", "GameCube", "GC", 0xFF4B3F9E, setOf("gc", "gamecube", "ngc"), setOf("rvz", "iso", "gcm", "gcz", "ciso"), "Nintendo - GameCube"),
    Console("wii", "Wii", "Wii", 0xFF3A9BC1, setOf("wii"), setOf("wbfs", "rvz", "iso", "wad"), "Nintendo - Wii"),
    Console("wiiu", "Wii U", "Wii U", 0xFF1C8FB0, setOf("wiiu"), setOf("wua", "wud", "wux", "wuhb", "rpx"), "Nintendo - Wii U"),
    Console("switch", "Nintendo Switch", "Switch", 0xFFD03A3A, setOf("switch", "nsw"), setOf("nsp", "xci", "nup")),
    Console("gb", "Game Boy", "GB", 0xFF7C8B3A, setOf("gb", "gameboy"), archives + setOf("gb"), "Nintendo - Game Boy"),
    Console("gbc", "Game Boy Color", "GBC", 0xFF1A9A9A, setOf("gbc", "gameboycolor"), archives + setOf("gbc", "gb"), "Nintendo - Game Boy Color"),
    Console("gba", "Game Boy Advance", "GBA", 0xFF5146B8, setOf("gba", "gameboyadvance"), archives + setOf("gba"), "Nintendo - Game Boy Advance"),
    Console("nds", "Nintendo DS", "DS", 0xFF6B7785, setOf("nds", "ds"), archives + setOf("nds"), "Nintendo - Nintendo DS"),
    Console("n3ds", "Nintendo 3DS", "3DS", 0xFFC2374F, setOf("n3ds", "3ds"), setOf("3ds", "cci", "cxi", "cia", "3dsx", "zcci", "zcxi"), "Nintendo - Nintendo 3DS"),
    Console("virtualboy", "Virtual Boy", "VB", 0xFFA3262B, setOf("virtualboy", "vb"), archives + setOf("vb", "vboy"), "Nintendo - Virtual Boy"),
    Console("megadrive", "Mega Drive", "MD", 0xFF2D3E63, setOf("megadrive", "genesis", "md"), archives + setOf("md", "gen", "smd"), "Sega - Mega Drive - Genesis"),
    Console("mastersystem", "Master System", "SMS", 0xFFA83246, setOf("mastersystem", "sms"), archives + setOf("sms"), "Sega - Master System - Mark III"),
    Console("gamegear", "Game Gear", "GG", 0xFF3F6FA8, setOf("gamegear", "gg"), archives + setOf("gg"), "Sega - Game Gear"),
    Console("segacd", "Mega-CD", "MCD", 0xFF2F5C7E, setOf("segacd", "megacd"), discs, "Sega - Mega-CD - Sega CD"),
    Console("sega32x", "32X", "32X", 0xFF7A3B5E, setOf("sega32x", "sega32", "32x"), archives + setOf("32x"), "Sega - 32X"),
    Console("saturn", "Saturn", "SAT", 0xFF4A5A8C, setOf("saturn", "segasaturn"), discs, "Sega - Saturn"),
    Console("dreamcast", "Dreamcast", "DC", 0xFFD9772B, setOf("dreamcast", "dc"), archives + setOf("gdi", "cdi", "chd", "cue", "m3u"), "Sega - Dreamcast"),
    Console("psx", "PlayStation", "PS1", 0xFF5B6CA8, setOf("psx", "ps", "ps1", "playstation", "playstation1", "psone"), discs + setOf("pbp", "ecm"), "Sony - PlayStation"),
    Console("ps2", "PlayStation 2", "PS2", 0xFF243C9C, setOf("ps2", "playstation2"), setOf("iso", "chd", "cso", "gz", "bin"), "Sony - PlayStation 2"),
    Console("psp", "PlayStation Portable", "PSP", 0xFF3B4A5A, setOf("psp"), setOf("iso", "cso", "chd", "pbp"), "Sony - PlayStation Portable"),
    Console("psvita", "PlayStation Vita", "Vita", 0xFF2A5FA5, setOf("psvita", "vita"), setOf("psvita"), "Sony - PlayStation Vita"),
    Console("arcade", "Arcade", "Arcade", 0xFFB5472F, setOf("arcade", "mame", "fbneo", "fba", "cps", "cps1", "cps2", "cps3"), archives, "FBNeo - Arcade Games"),
    Console("neogeo", "Neo Geo", "NEO", 0xFFB08A2E, setOf("neogeo", "neogeoaes", "neogeomvs"), archives + setOf("neo"), "SNK - Neo Geo"),
    Console("ngp", "Neo Geo Pocket", "NGP", 0xFF5E6B73, setOf("ngp", "neogeopocket"), archives + setOf("ngp"), "SNK - Neo Geo Pocket"),
    Console("ngpc", "Neo Geo Pocket Color", "NGPC", 0xFF3E8074, setOf("ngpc", "neogeopocketcolor"), archives + setOf("ngc", "ngpc"), "SNK - Neo Geo Pocket Color"),
    Console("pcengine", "PC Engine", "PCE", 0xFFC2572B, setOf("pcengine", "pce", "tg16", "turbografx16", "turbografx", "pcenginecd", "turbografxcd", "tgcd"), archives + discs + setOf("pce", "sgx"), "NEC - PC Engine - TurboGrafx 16"),
    Console("wonderswan", "WonderSwan", "WS", 0xFF4F7F8F, setOf("wonderswan", "ws"), archives + setOf("ws"), "Bandai - WonderSwan"),
    Console("wonderswancolor", "WonderSwan Color", "WSC", 0xFF7C5AA6, setOf("wonderswancolor", "wsc"), archives + setOf("wsc"), "Bandai - WonderSwan Color"),
    Console("atari2600", "Atari 2600", "2600", 0xFF8A4B2A, setOf("atari2600"), archives + setOf("a26", "bin"), "Atari - 2600"),
    Console("atarilynx", "Atari Lynx", "Lynx", 0xFFB07A22, setOf("atarilynx", "lynx"), archives + setOf("lnx", "lyx"), "Atari - Lynx"),
)

private val consolesById = consoles.associateBy { it.id }

fun consoleById(id: String): Console? = consolesById[id]

/** These have games named like "mslug", which says nothing to a search by title. */
val arcadeConsoles = setOf("arcade", "neogeo")

fun consoleForFolder(name: String): Console? {
    val key = folderKey(name)
    val withoutMaker = makers.find { key.startsWith(it) }?.let(key::removePrefix)
    return consolesByFolder[key] ?: consolesByFolder[withoutMaker]
}

private fun folderKey(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

/** People also write "Nintendo GameCube". */
private val makers = listOf("nintendo", "sony", "sega", "atari", "snk", "nec", "bandai")

/** By the usual folder names, and the full names that we and libretro use. */
private val consolesByFolder = consoles.flatMap { console ->
    (console.folders + listOfNotNull(console.name, console.libretro).map(::folderKey)).map { it to console }
}.toMap()

/** The console for an extension that only one console uses. */
fun consoleForExtension(extension: String): Console? =
    if (extension in ambiguous) null else consoles.singleOrNull { extension in it.extensions }
