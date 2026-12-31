package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitlesTest {
    @Test
    fun `jingles from the game's own console come first`() {
        val index = TitleIndex(
            listOf(
                Jingle("Example Quest", "a.ogg", "psx"),
                Jingle("Example Quest", "b.ogg", "gba"),
                Jingle("Example Quest 2", "c.ogg", "gba"),
            ),
        ) { it.title }
        val game = Game("uri", "Example Quest (USA).zip", "Example Quest", "gba", emptyList())
        assertEquals(listOf("b.ogg", "a.ogg"), jinglesFor(game, index).map { it.file })
    }

    @Test
    fun `server addresses get a scheme and lose the last slash`() {
        assertEquals("http://romm.local:8080", serverUrl(" romm.local:8080/ "))
        assertEquals("https://romm.example", serverUrl("https://romm.example"))
    }

    @Test
    fun `articles and numerals can be written either way`() {
        assertTrue(sameTitle("Legend of Zelda, The - Ocarina of Time (USA)", "The Legend of Zelda: Ocarina of Time"))
        assertTrue(sameTitle("Contra III - The Alien Wars", "Contra 3: The Alien Wars"))
        assertFalse(sameTitle("Final Fantasy VI", "Final Fantasy VII"))
    }

    @Test
    fun `accents and the word version don't make a different game`() {
        assertTrue(sameTitle("Pokémon Ruby", "Pokemon: Ruby Version"))
        assertFalse(sameTitle("Super Mario Galaxy 2", "Super Mario Galaxy"))
        assertFalse(sameTitle("", "(USA)"))
        assertTrue(sameTitle("Dragon Ball Fusions (USA) Decrypted", "Dragon Ball Fusions"))
    }

    @Test
    fun `search finds every word, however it is written`() {
        assertTrue(matches("The Legend of Zelda: Link's Awakening DX", "zelda link"))
        assertTrue(matches("Pokémon: Crystal Version", "pokemon CRYS"))
        assertFalse(matches("Pokémon: Crystal Version", "pokemon gold"))
    }
}
