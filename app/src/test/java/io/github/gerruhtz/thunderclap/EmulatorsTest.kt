package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmulatorsTest {
    @Test
    fun `every console can be played`() {
        val playable = emulators.flatMap { it.consoles }.toSet()
        assertEquals(consoles.map { it.id }.toSet(), playable)
    }

    @Test
    fun `nothing is in the lists twice`() {
        assertEquals(emulators.size, emulators.distinctBy { it.id }.size)
        assertEquals(consoles.size, consoles.distinctBy { it.id }.size)
        val folders = consoles.flatMap { it.folders }
        assertEquals(folders.size, folders.toSet().size)
    }

    @Test
    fun `folder names are found however they are written`() {
        assertTrue(consoles.flatMap { it.folders }.all { name -> name.all { it.isLetterOrDigit() && !it.isUpperCase() } })
        val expected = mapOf("Neo-Geo Pocket Color" to "ngpc", "sega32" to "sega32x", "dc" to "dreamcast", "tg16" to "pcengine", "PS Vita" to "psvita", "Wii U" to "wiiu")
        expected.forEach { (folder, id) -> assertEquals(id, consoleForFolder(folder)?.id) }
    }

    @Test
    fun `full names work as folder names`() {
        val expected = mapOf(
            "Nintendo 64" to "n64", "Super Nintendo" to "snes", "Nintendo DS" to "nds", "Nintendo 3DS" to "n3ds", "Nintendo Switch" to "switch",
            "Nintendo GameCube" to "gc", "Nintendo Wii U" to "wiiu", "PlayStation 1" to "psx", "PSOne" to "psx", "Sony PlayStation 2" to "ps2",
            "PlayStation Portable" to "psp", "Sega Genesis" to "megadrive", "Sega - Mega Drive - Genesis" to "megadrive", "Sega CD" to "segacd",
            "Nintendo - Game Boy Advance" to "gba", "Atari 2600" to "atari2600", "PlayStation 3" to null, "Nintendo" to null, "ROMs" to null,
        )
        expected.forEach { (folder, id) -> assertEquals(folder, id, consoleForFolder(folder)?.id) }
        assertEquals(consoles, consoles.map { consoleForFolder(it.name) })
    }
}
