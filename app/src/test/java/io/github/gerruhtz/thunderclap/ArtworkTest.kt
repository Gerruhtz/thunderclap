package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtworkTest {
    private val names = listOf(
        "Mario _ Luigi - Bowser's Inside Story (Europe)",
        "Mario _ Luigi - Bowser's Inside Story (USA)",
        "Pokemon - Black Version (USA)",
    )

    @Test
    fun `ignores release numbers, group tags and replaced characters`() {
        assertEquals(
            "Pokemon - Black Version (USA)",
            TitleIndex(names) { it }.best("5585 - Pokemon - Black Version (Group).nds"),
        )
    }

    @Test
    fun `prefers the matching region`() {
        assertEquals(names[1], TitleIndex(names) { it }.best("Mario & Luigi - Bowser's Inside Story (USA) (Rev 1).nds"))
        assertEquals(names[0], TitleIndex(names) { it }.best("Mario & Luigi - Bowser's Inside Story (Europe).nds"))
    }

    @Test
    fun `prefers the plain release over special editions`() {
        val editions = listOf("Contra III (USA) (Virtual Console)", "Contra III (USA)", "Contra III (World)")
        assertEquals("Contra III (USA)", TitleIndex(editions) { it }.best("Contra III (USA) (Rev 1).zip"))
    }

    @Test
    fun `never settles for a different game`() {
        assertNull(TitleIndex(names) { it }.best("Pokemon - White Version (USA).nds"))
        assertNull(TitleIndex(names) { it }.best("(USA).nds"))
    }

    @Test
    fun `reads image links from a directory page`() {
        val page = """<a href="../">../</a> <a href="A%20%28USA%29.png">A (USA).png</a> 1 <a href="B&amp;C.png">B</a>"""
        assertEquals(listOf("A%20%28USA%29", "B&C"), linkedImages(page))
    }

    @Test
    fun `unsafe characters are replaced`() {
        assertEquals("Ratchet _ Clank (USA)", safeArtName("Ratchet & Clank (USA)"))
    }
}
