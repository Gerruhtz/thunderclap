package io.github.gerruhtz.thunderclap

import org.junit.Assert.assertEquals
import org.junit.Test

class GridLayoutTest {
    // Row 0: a wide tile, then 1 and 2. Row 1: 3 to 6. Row 2: 7.
    private val grid = GridLayout(listOf(2, 1, 1, 1, 1, 1, 1, 1), columns = 4)

    @Test
    fun `sideways moves go tile by tile and stop at the ends`() {
        assertEquals(1, grid.move(0, 1, 0))
        assertEquals(3, grid.move(2, 1, 0))
        assertEquals(0, grid.move(0, -1, 0))
        assertEquals(7, grid.move(7, 1, 0))
    }

    @Test
    fun `vertical moves follow the column across a wide tile`() {
        assertEquals(5, grid.move(1, 0, 1))
        assertEquals(1, grid.move(5, 0, -1))
        assertEquals(0, grid.move(4, 0, -1))
    }

    @Test
    fun `down reaches a half-filled row and stops at the last`() {
        assertEquals(7, grid.move(6, 0, 1))
        assertEquals(7, grid.move(7, 0, 1))
        assertEquals(0, grid.move(0, 0, -1))
    }

    @Test
    fun `an empty grid stays at zero`() {
        assertEquals(0, GridLayout(emptyList(), 4).move(0, 0, 1))
    }
}
