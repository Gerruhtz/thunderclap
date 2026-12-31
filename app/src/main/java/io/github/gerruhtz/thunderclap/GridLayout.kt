package io.github.gerruhtz.thunderclap

/** Moves through a grid where some tiles are wider, wrapping rows like Compose's grid does. */
class GridLayout(spans: List<Int>, columns: Int) {
    private class Slot(val index: Int, val row: Int, val cells: IntRange)

    private val slots: List<Slot>

    init {
        var row = 0
        var cell = 0
        slots = spans.mapIndexed { index, span ->
            if (cell + span > columns) {
                row++
                cell = 0
            }
            Slot(index, row, cell until cell + span).also { cell += span }
        }
    }

    fun move(from: Int, dx: Int, dy: Int): Int {
        val start = slots.getOrNull(from) ?: return 0
        if (dy == 0) return (from + dx).coerceIn(0, slots.lastIndex)
        val row = slots.filter { it.row == start.row + dy }
        // A half-filled row may have nothing straight below: go to its last tile.
        return (row.find { start.cells.first in it.cells } ?: row.lastOrNull() ?: start).index
    }
}
