package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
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
    fun `ScreenScraper images prefer the game's region, then the world`() {
        val media = listOf("jp", "us", "wor", "eu").map { ScreenScraper.Media("ss", it, it) }
        assertEquals("eu", bestMedia(media, "Example (Europe).zip")?.region)
        assertEquals("wor", bestMedia(media, "Example.zip")?.region)
        assertEquals("jp", bestMedia(media.take(1), "Example (USA).zip")?.region)
    }
}
