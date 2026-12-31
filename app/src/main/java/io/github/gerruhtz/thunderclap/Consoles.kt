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
    Console("snes", "Super Nintendo", "SNES", 0xFF6A5ACD, setOf("snes", "sfc", "superfamicom"), archives + setOf("sfc", "smc"), "Nintendo - Super Nintendo Entertainment System"),
    Console("n64", "Nintendo 64", "N64", 0xFF1E8E4E, setOf("n64"), archives + setOf("z64", "n64", "v64"), "Nintendo - Nintendo 64"),
    Console("gc", "GameCube", "GC", 0xFF4B3F9E, setOf("gc", "gamecube", "ngc"), setOf("rvz", "iso", "gcm", "gcz", "ciso"), "Nintendo - GameCube"),
    Console("wii", "Wii", "Wii", 0xFF3A9BC1, setOf("wii"), setOf("wbfs", "rvz", "iso", "wad"), "Nintendo - Wii"),
    Console("switch", "Nintendo Switch", "Switch", 0xFFD03A3A, setOf("switch", "nsw"), setOf("nsp", "xci", "nup")),
    Console("gb", "Game Boy", "GB", 0xFF7C8B3A, setOf("gb", "gameboy"), archives + setOf("gb"), "Nintendo - Game Boy"),
    Console("gbc", "Game Boy Color", "GBC", 0xFF1A9A9A, setOf("gbc", "gameboycolor"), archives + setOf("gbc", "gb"), "Nintendo - Game Boy Color"),
    Console("gba", "Game Boy Advance", "GBA", 0xFF5146B8, setOf("gba", "gameboyadvance"), archives + setOf("gba"), "Nintendo - Game Boy Advance"),
    Console("nds", "Nintendo DS", "DS", 0xFF6B7785, setOf("nds", "ds"), archives + setOf("nds"), "Nintendo - Nintendo DS"),
    Console("n3ds", "Nintendo 3DS", "3DS", 0xFFC2374F, setOf("n3ds", "3ds"), setOf("3ds", "cci", "cxi", "cia", "3dsx", "zcci", "zcxi"), "Nintendo - Nintendo 3DS"),
    Console("megadrive", "Mega Drive", "MD", 0xFF2D3E63, setOf("megadrive", "genesis", "md"), archives + setOf("md", "gen", "smd"), "Sega - Mega Drive - Genesis"),
    Console("mastersystem", "Master System", "SMS", 0xFFA83246, setOf("mastersystem", "sms"), archives + setOf("sms"), "Sega - Master System - Mark III"),
    Console("gamegear", "Game Gear", "GG", 0xFF3F6FA8, setOf("gamegear", "gg"), archives + setOf("gg"), "Sega - Game Gear"),
    Console("psx", "PlayStation", "PS1", 0xFF5B6CA8, setOf("psx", "ps", "ps1", "playstation"), discs + setOf("pbp", "ecm"), "Sony - PlayStation"),
    Console("ps2", "PlayStation 2", "PS2", 0xFF243C9C, setOf("ps2", "playstation2"), setOf("iso", "chd", "cso", "gz", "bin"), "Sony - PlayStation 2"),
    Console("psp", "PlayStation Portable", "PSP", 0xFF3B4A5A, setOf("psp"), setOf("iso", "cso", "chd", "pbp"), "Sony - PlayStation Portable"),
)

private val consolesById = consoles.associateBy { it.id }

fun consoleById(id: String): Console? = consolesById[id]

fun consoleForFolder(name: String): Console? {
    val key = name.lowercase().filter { it.isLetterOrDigit() }
    return consoles.find { key in it.folders }
}

/** The console for an extension that only one console uses. */
fun consoleForExtension(extension: String): Console? =
    if (extension in ambiguous) null else consoles.singleOrNull { extension in it.extensions }
