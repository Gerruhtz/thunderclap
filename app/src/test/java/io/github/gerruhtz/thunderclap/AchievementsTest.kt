package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
import org.junit.Test

class AchievementsTest {
    @Test
    fun `earned achievements come first, newest on top`() {
        val json = """{"ID": 1, "Achievements": {
            "1": {"ID": 1, "Title": "A", "Points": 5, "BadgeName": "11", "DisplayOrder": 2},
            "2": {"ID": 2, "Title": "B", "Points": 5, "BadgeName": "12", "DisplayOrder": 1},
            "3": {"ID": 3, "Title": "C", "Points": 5, "BadgeName": "13", "DisplayOrder": 3, "DateEarned": "2026-01-02 10:00:00"},
            "4": {"ID": 4, "Title": "D", "Points": 5, "BadgeName": "14", "DisplayOrder": 4, "DateEarned": "2026-03-01 10:00:00"}
        }}"""
        val found = achievements(json)
        assertEquals(listOf("D", "C", "B", "A"), found.map { it.title })
        assertEquals(listOf(true, true, false, false), found.map { "_lock" !in it.badge })
    }

    @Test
    fun `a game without achievements is no error`() {
        assertEquals(emptyList<Achievement>(), achievements("""{"ID": 1, "Achievements": []}"""))
    }
}
