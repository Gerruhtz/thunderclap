package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScannerTest {
    private fun file(name: String) = Node(name, "uri:$name", isFolder = false)
    private fun folder(name: String, vararg children: Node) =
        Node(name, "uri:$name", isFolder = true) { children.toList() }

    private fun scanNames(vararg roots: Node) =
        scan(roots.toList()).map { it.consoleId to it.fileName }.toSet()

    @Test
    fun `folder names decide the console`() {
        val root = folder("ROM", folder("gb", file("A.zip")), folder("GBA", file("B.zip")), folder("ps", file("C.chd")))
        assertEquals(setOf("gb" to "A.zip", "gba" to "B.zip", "psx" to "C.chd"), scanNames(root))
    }

    @Test
    fun `picking a console folder directly works`() {
        assertEquals(setOf("snes" to "A.zip"), scanNames(folder("snes", file("A.zip"))))
    }

    @Test
    fun `extensions are the fallback in unknown folders`() {
        val root = folder("Stuff", file("A.gba"), file("B.zip"), folder("More", file("C.nds"), file("D.iso")))
        assertEquals(setOf("gba" to "A.gba", "nds" to "C.nds"), scanNames(root))
    }

    @Test
    fun `tracks are hidden behind their cue but a lone bin is a game`() {
        val root = folder(
            "ps",
            file("Castle (Europe).cue"),
            file("Castle (Europe) (Track 1).bin"),
            file("Castle (Europe) (Track 2).bin"),
            file("Warrior (Europe).bin"),
        )
        val games = scan(listOf(root))
        assertEquals(listOf("Castle (Europe).cue", "Warrior (Europe).bin"), games.map { it.fileName })
        assertEquals(
            listOf("uri:Castle (Europe) (Track 1).bin", "uri:Castle (Europe) (Track 2).bin"),
            games.first().related,
        )
    }

    @Test
    fun `save data, hidden files and firmware are not games`() {
        val root = folder(
            "ROM",
            folder("psp", file("Game.iso"), folder("PSP", folder("SAVEDATA", file("Fake.iso")), file(".nomedia"))),
            folder("BIOS", file("SCPH1001.BIN"), file("Firmware.zip"), file("prod.keys")),
        )
        assertEquals(setOf("psp" to "Game.iso"), scanNames(root))
    }

    @Test
    fun `shared extensions do not identify a console`() {
        assertNull(consoleForExtension("zip"))
        assertNull(consoleForExtension("iso"))
        assertEquals("n64", consoleForExtension("z64")?.id)
    }

    @Test
    fun `copies of a game show their region and version`() {
        val root = folder("n64", file("Ocarina (USA).z64"), file("Ocarina (U) (V1.2) [!].z64"), file("Mario (USA).z64"))
        assertEquals(
            listOf("Mario", "Ocarina (U) (V1.2) [!]", "Ocarina (USA)"),
            scan(listOf(root)).map { it.title },
        )
    }

    @Test
    fun `titles are cleaned up`() {
        val expected = mapOf(
            "Legend of Zelda, The - Oracle of Ages (USA, Australia).zip" to "The Legend of Zelda: Oracle of Ages",
            "Legend of Zelda_ The - Link's Awakening DX (USA_ Europe) (Rev 2).zip" to "The Legend of Zelda: Link's Awakening DX",
            "4171 - Mario & Luigi - Bowser's Inside Story (US)(M3)(XenoPhobia).nds" to "Mario & Luigi: Bowser's Inside Story",
            "Ocarina of Time (U) (V1.2) [!].z64" to "Ocarina of Time",
            "Shadow of the Colossus (USA).iso" to "Shadow of the Colossus",
            "Dragon Ball Fusions (USA) Decrypted.cxi" to "Dragon Ball Fusions",
            "(USA).zip" to "(USA)",
        )
        expected.forEach { (name, title) -> assertEquals(title, cleanTitle(name)) }
    }

    @Test
    fun `a game made of several files is the same as its folder on RomM`() {
        val game = Game("uri", "Dr. X (USA).cue", "Dr. X", "psx", listOf("a", "b"), size = 10, relatedSize = 90)
        assertEquals(setKey("psx", "Dr. X (USA)", 100), game.fileKey)
    }

    @Test
    fun `other punctuation in the name does not make another game`() {
        fun key(name: String, size: Long = 5) = Game("uri", name, "", "gbc", size = size).fileKey
        assertEquals(key("Zelda, The - DX (USA, Europe).zip"), key("Zelda_ The - DX (USA_ Europe).zip"))
        assertNotEquals(key("Zelda.zip"), key("Zelda 2.zip"))
        assertNotEquals(key("Zelda.zip"), key("Zelda.zip", size = 6))
    }

    @Test
    fun `the tracks of a GDI disc belong to it`() {
        val disc = folder("Game (USA)", file("Game (USA).gdi"), file("track01.bin"), file("track02.raw"), file("notes.txt"))
        val game = scan(listOf(folder("dreamcast", disc))).single()
        assertEquals(listOf("uri:track01.bin", "uri:track02.raw"), game.related)
    }

    @Test
    fun `arcade firmware is not a game`() {
        assertEquals(setOf("neogeo" to "mslug.zip"), scanNames(folder("neogeo", file("mslug.zip"), file("neogeo.zip"))))
    }

    @Test
    fun `a folder that can't be read keeps its games`() {
        val card = Node("card", "uri:card", isFolder = true) { throw UnreadableFolder() }
        val old = Game("uri:card/A.gba", "A.gba", "A", "gba")
        val deleted = Game("uri:B.gba", "B.gba", "B", "gba")
        val result = scan(listOf(card, folder("gba", file("C.gba"))), listOf(old, deleted), emptyMap())
        assertEquals(listOf("A", "C"), result.games.map { it.title })
        assertEquals(listOf(card), result.unreadable)
    }

    @Test
    fun `usual names of folders are recognized`() {
        listOf("psx", "PS1", "ps", "PlayStation").forEach { assertEquals(it, "psx", consoleForFolder(it)?.id) }
    }

    private fun unknown(root: Node, choices: Map<String, FolderChoice> = emptyMap()) = scan(listOf(root), emptyList(), choices).unknown

    @Test
    fun `folders with unclear files are reported`() {
        val root = folder(
            "ROM",
            folder("Old stuff", file("A.cue"), file("A (Track 1).bin"), file("B.iso"), file("C.gba")),
            folder("BIOS", file("x.zip")),
            folder("Notes", file("readme.txt")),
            folder("snes", file("D.zip")),
        )
        val found = unknown(root).single()
        assertEquals("Old stuff" to 2, found.name to found.files)
        assertEquals(true, consoleById("psx") in found.candidates)
        assertEquals(false, consoleById("snes") in found.candidates)
    }

    @Test
    fun `folders of one game each are reported as the folder they are in`() {
        val root = folder("ROM", folder("Discs", folder("A", file("A.cue")), folder("B", file("B.chd"))))
        assertEquals(listOf("Discs" to 2), unknown(root).map { it.name to it.files })
        assertEquals(setOf("psx" to "A.cue", "psx" to "B.chd"), chosen(root, "uri:Discs", "psx"))
        val changeable = unknown(root, mapOf("uri:Discs" to FolderChoice.For(consoleById("psx")!!))).single()
        assertEquals(true, consoleById("saturn") in changeable.candidates)
    }

    private fun chosen(root: Node, uri: String, console: String) =
        scan(listOf(root), mapOf(uri to FolderChoice.For(consoleById(console)!!))).map { it.consoleId to it.fileName }.toSet()

    @Test
    fun `a chosen console leaves folders with a clear name alone`() {
        val root = folder("ROM", file("A.zip"), file("G.gba"), folder("gb", file("B.zip")), folder("More", file("C.zip")), folder("bios", file("D.zip")))
        assertEquals(setOf("n64" to "A.zip", "gba" to "G.gba", "gb" to "B.zip", "n64" to "C.zip"), chosen(root, "uri:ROM", "n64"))
    }

    @Test
    fun `a folder without games stays quiet`() {
        val root = folder("ROM", folder("Themes", file("A.zip"), folder("x", file("B.zip"))))
        val found = unknown(root, mapOf("uri:Themes" to FolderChoice.NoGames)).single()
        assertEquals(FolderChoice.NoGames, found.choice)
    }
}
