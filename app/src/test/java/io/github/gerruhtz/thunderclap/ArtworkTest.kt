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
            bestArtName("5585 - Pokemon - Black Version (Group).nds", names),
        )
    }

    @Test
    fun `prefers the matching region`() {
        assertEquals(names[1], bestArtName("Mario & Luigi - Bowser's Inside Story (USA) (Rev 1).nds", names))
        assertEquals(names[0], bestArtName("Mario & Luigi - Bowser's Inside Story (Europe).nds", names))
    }

    @Test
    fun `never settles for a different game`() {
        assertNull(bestArtName("Pokemon - White Version (USA).nds", names))
        assertNull(bestArtName("(USA).nds", names))
    }

    @Test
    fun `unsafe characters are replaced`() {
        assertEquals("Ratchet _ Clank (USA)", safeArtName("Ratchet & Clank (USA)"))
    }
}
