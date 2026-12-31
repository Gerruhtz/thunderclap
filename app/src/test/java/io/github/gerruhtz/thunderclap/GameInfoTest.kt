package io.github.gerruhtz.thunderclap

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameInfoTest {
    @Test
    fun `reads what RomM knows`() {
        val rom = JSONObject(
            """{"summary": " About a quest. ", "metadatum": {"genres": ["Adventure", "Puzzle", "Action"],
            "companies": ["Publisher"], "developers": ["Studio"], "player_count": "1-4", "first_release_date": 913420800000}}""",
        )
        val info = rommInfo(rom)
        assertEquals("About a quest.", info.summary)
        assertEquals("1998  ·  Adventure, Puzzle  ·  1-4 players  ·  Studio", info.facts)
    }

    @Test
    fun `a game RomM doesn't recognize has no info`() {
        assertTrue(rommInfo(JSONObject("""{"summary": null, "metadatum": null}""")).isEmpty)
        assertTrue(rommInfo(JSONObject("""{"metadatum": {"genres": [], "player_count": "", "first_release_date": null}}""")).isEmpty)
    }

    @Test
    fun `one player is not several`() {
        assertEquals("1 player", GameInfo(null, null, emptyList(), "1", null, "").facts)
    }

    @Test
    fun `tells articles about games from others`() {
        assertTrue(describesGame("2003 video game"))
        assertTrue(describesGame("2010 role-playing video games"))
        assertFalse(describesGame("Video game series"))
        assertFalse(describesGame("Japanese media franchise"))
        assertFalse(describesGame("American video game developer"))
        assertFalse(describesGame(""))
    }

    @Test
    fun `articles can be called several things`() {
        assertEquals(
            listOf("Example: Black Version (video game)", "Example: Black Version", "Example Black Version"),
            namesFor("Example: Black Version (USA)"),
        )
    }

    @Test
    fun `genres are short`() {
        assertEquals("Role-playing", shortGenre("role-playing video game"))
        assertEquals("Platform", shortGenre("platform game"))
        assertEquals("Action-adventure", shortGenre("action-adventure"))
        assertTrue(saysHowItPlays("puzzle video game"))
        assertFalse(saysHowItPlays("Christmas video game"))
        assertFalse(saysHowItPlays("science fiction video game"))
    }
}
