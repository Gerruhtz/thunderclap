package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadTest {
    private fun folder(name: String, vararg children: Node) =
        Node(name, "uri:$name", isFolder = true) { children.toList() }

    private fun target(console: String, vararg roots: Node) =
        downloadFolder(roots.toList(), consoleById(console)!!)?.let { it.parent.name to it.create }

    @Test
    fun `games go in the folder their console already has`() {
        val root = folder("ROM", folder("GBA"), folder("ps"))
        assertEquals("ps" to null, target("psx", root))
        assertEquals("GBA" to null, target("gba", folder("GBA")))
    }

    @Test
    fun `a new folder goes next to the other consoles`() {
        val root = folder("Emulation", folder("bios"), folder("roms", folder("gba"), folder("snes")))
        assertEquals("roms" to "psp", target("psp", root))
        assertEquals("ROM" to "psp", target("psp", folder("ROM")))
    }

    @Test
    fun `another console's folder is no place for a game`() {
        assertNull(target("psp", folder("gba")))
        assertEquals("ROM" to "psp", target("psp", folder("gba"), folder("ROM")))
    }

    @Test
    fun `every console gets a folder that scans recognize`() {
        for (console in consoles) assertEquals(console, consoleForFolder(console.id))
    }

    @Test
    fun `unfinished downloads are not games`() {
        val part = Node("Game.iso.part", "uri:part", isFolder = false)
        assertEquals(emptyList<Game>(), scan(listOf(folder("psp", part))))
    }

    @Test
    fun `file names lose what a memory card can't store`() {
        assertEquals("What_ A_B (USA).zip", safeFileName("What? A/B (USA).zip"))
    }

    @Test
    fun `jumping goes from letter to letter`() {
        val titles = listOf("1942", "3D Tetris", "Advance", "Aria", "Banjo", "banned", "Castle")
        assertEquals(2, letterJump(titles, 0, forward = true))
        assertEquals(4, letterJump(titles, 3, forward = true))
        assertEquals(6, letterJump(titles, 6, forward = true))
        assertEquals(4, letterJump(titles, 5, forward = false))
        assertEquals(2, letterJump(titles, 4, forward = false))
        assertEquals(0, letterJump(titles, 1, forward = false))
        assertEquals(0, letterJump(emptyList(), 0, forward = true))
    }

    @Test
    fun `uploads are cut up the way RomM expects`() {
        for (total in listOf(1L, 16L * 1024 * 1024, 16L * 1024 * 1024 + 1, 100_000_007L, 13_248_000_123L)) {
            val chunks = Chunks(total)
            val sizes = (0 until chunks.count).map { chunks.size(it).toLong() }
            // RomM's own rule: every part is ceil(total / count), the last gets the rest.
            val expected = (total + chunks.count - 1) / chunks.count
            assertEquals(total, sizes.sum())
            assertEquals(List(chunks.count - 1) { expected }, sizes.dropLast(1))
            assertEquals(true, sizes.all { it in 1..64L * 1024 * 1024 })
        }
    }

    @Test
    fun `only the same file counts as a copy`() {
        val here = Game("content:1", "Game (USA).zip", "Game", "gba", size = 100)
        assertEquals(here.fileKey, here.copy(uri = "romm:1", fileName = "GAME (USA).zip").fileKey)
        for (other in listOf(here.copy(size = 101), here.copy(consoleId = "gb"), here.copy(fileName = "Game (Europe).zip"))) {
            assertNotEquals(here.fileKey, other.fileKey)
        }
    }

    @Test
    fun `a folder the user chose a console for gets its downloads`() {
        val mine = Node("My discs", "uri:mine", isFolder = true)
        val root = Node("ROM", "uri:rom", isFolder = true) { listOf(mine) }
        val target = downloadFolder(listOf(root), consoleById("psx")!!, mapOf("uri:mine" to FolderChoice.For(consoleById("psx")!!)))
        assertEquals(mine to null, target!!.parent to target.create)
    }
}
