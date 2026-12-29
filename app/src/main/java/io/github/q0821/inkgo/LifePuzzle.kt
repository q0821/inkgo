package io.github.q0821.inkgo

import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal class LifePuzzle private constructor(val number: Int, entry: String, val legacy: Boolean) {
    val size = 13
    val live = entry.first() == 'L'
    val defender = if (!legacy && number % 4 >= 2) 2 else 1
    val firstColor = if (live) defender else 3 - defender
    private val chain = if (defender == 1) "黑棋" else "白棋"
    val title = (if (firstColor == 1) "黑先" else "白先") +
        if (live) "：讓圈起的${chain}做活" else "：吃掉圈起的$chain"
    val level get() = if (legacy) "舊題" else levels[number / PER_LEVEL]
    val window: BoardWindow
    val target: Set<Int>
    private val stones = IntArray(size * size)
    private val lines: List<IntArray>
    val answer get() = lines.first().first()
    val depth get() = lines.first().size
    val hint get() = when {
        live && depth == 1 -> "找一手，把這串棋的眼位分成兩邊。"
        live -> "先算被包圍的棋還有幾口氣，提掉後哪裡能做眼？"
        depth == 3 -> "對方最想在哪裡分成兩眼？先搶那一點。"
        else -> "別急著填滿。想想被提掉後，還能從哪裡再下。"
    }

    init {
        val parts = entry.substring(1).split(' ')
        val rows = parts.first().split('/')
        val width = rows.first().length + 2
        val height = rows.size + 2
        // The wall is one connected chain. The outside stones leave it no external liberties.
        val x = if (legacy) 2 + number / 2 % 3 * 2 else if (number % 5 == 0) 2 else (size - width + 2) / 2
        val y = if (legacy) 3 + number / 6 else if (number % 7 == 0) 2 else (size - height + 2) / 2
        fun point(a: Int, b: Int) = if (legacy && number / 2 % 4 >= 2) (y - 1 + a) * size + x + 1 + b
            else (y + b) * size + x + a
        val points = IntArray(parts.first().length)
        var index = 0
        target = buildSet {
            for (b in -1 until height - 1) for (a in -1 until width - 1) {
                val p = point(a, b)
                val cell = rows.getOrNull(b)?.getOrNull(a) ?: '#'
                if (cell == '#') {
                    stones[p] = defender
                    add(p)
                } else {
                    points[index++] = p
                    if (cell == 'o') stones[p] = 3 - defender
                }
            }
        }
        for (a in -1 until width - 1) {
            stones[point(a, -2)] = 3 - defender
            stones[point(a, height - 1)] = 3 - defender
        }
        for (b in -1 until height - 1) {
            stones[point(-2, b)] = 3 - defender
            stones[point(width - 1, b)] = 3 - defender
        }
        window = BoardWindow.around(size, point(-2, -2), point(width - 1, height - 1))
        lines = List(parts.size - 1) { i ->
            val path = parts[i + 1]
            IntArray(path.length) { points[path[it].digitToInt()] }
        }
    }

    fun board() = Game(size, setup = stones, whiteFirst = firstColor == 2)
    fun line(move: Int) = lines.firstOrNull { it.first() == move }

    fun explain(board: Game, line: IntArray): String {
        val correct = line.first() == answer
        if (board.moves.size == line.size) return if (correct == live) {
            "眼位已分開，對方不能同時填掉兩邊的氣。"
        } else "最後一口氣被填上，圈起的${chain}就被提走了。"
        if (board.moves.size == 1 && !correct) return if (live) "這裡還救不了整串。看看對方怎麼縮小眼位。"
            else "對方還有辦法做出兩眼。看看下一手。"
        val playing = if (board.turn == 1) "黑" else "白"
        val next = coordinate(line[board.moves.size], size)
        return when {
            board.turn == defender -> "$playing $next：試著分開眼位，保住這串棋。"
            board.moves.size == line.lastIndex -> "$playing $next：填上最後一口氣。"
            else -> "$playing $next：縮小眼位，不讓對方分成兩眼。"
        }
    }

    companion object {
        const val PER_LEVEL = 20
        val levels = listOf("入門", "基礎", "進階", "挑戰", "困難")
        val COUNT get() = puzzleBook.size
        fun index(start: LocalDate, day: LocalDate) = Math.floorMod(ChronoUnit.DAYS.between(start, day), COUNT.toLong()).toInt()
        fun at(number: Int) = LifePuzzle(number, puzzleBook[number], false)

        // v1.3 saved only the date. Reconstruct the original straight/bent three at its old location.
        fun legacy(date: LocalDate): LifePuzzle {
            val number = Math.floorMod(date.toEpochDay(), 30L).toInt()
            val shape = if (number / 2 % 2 == 0) "..." else "../#."
            val entry = if (number % 2 == 0) "L$shape 1 0121 2101" else "K$shape 102 01 21"
            return LifePuzzle(number, entry, true)
        }
    }
}
