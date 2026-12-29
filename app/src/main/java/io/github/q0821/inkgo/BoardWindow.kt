package io.github.q0821.inkgo

/** Visible intersections, in full-board coordinates (right and bottom exclusive). */
internal data class BoardWindow(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val columns get() = right - left
    val rows get() = bottom - top
    fun centerPoint(size: Int) = pointAt(columns / 2, rows / 2, size)

    fun contains(point: Int, size: Int) = point >= 0 &&
        point % size in left until right && point / size in top until bottom

    fun pointAt(column: Int, row: Int, size: Int) = if (column in 0 until columns && row in 0 until rows)
        (top + row) * size + left + column else -1

    inline fun forEachPoint(size: Int, action: (Int) -> Unit) {
        for (row in top until bottom) for (point in row * size + left until row * size + right) action(point)
    }

    companion object {
        fun full(size: Int) = BoardWindow(0, 0, size, size)

        // Keep one empty line of context outside the setup where the real board allows it.
        fun around(size: Int, first: Int, last: Int) = BoardWindow(
            (first % size - 1).coerceAtLeast(0), (first / size - 1).coerceAtLeast(0),
            (last % size + 2).coerceAtMost(size), (last / size + 2).coerceAtMost(size)
        )
    }
}
