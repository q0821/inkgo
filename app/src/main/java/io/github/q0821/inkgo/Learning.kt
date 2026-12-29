package io.github.q0821.inkgo

import android.content.SharedPreferences
import java.time.LocalDate

internal class Players(private val prefs: SharedPreferences) {
    var active = prefs.getLong("activePlayer", 1L)
        private set

    init {
        if (!prefs.contains("player:1")) {
            val editor = prefs.edit().putString("player:1", "玩家 1")
            for ((key, value) in prefs.all) {
                if (key == "current" || key.startsWith("game:")) {
                    editor.putString("p:1:$key", value as String).remove(key)
                }
            }
            editor.apply()
        }
    }

    val names get() = prefs.all.mapNotNull { (key, value) ->
        key.removePrefix("player:").takeIf { key.startsWith("player:") }?.toLongOrNull()?.let { it to value as String }
    }.sortedBy { it.first }
    val name get() = prefs.getString("player:$active", "玩家 1")!!
    private val prefix get() = "p:$active:"

    fun select(id: Long) {
        active = id
        prefs.edit().putLong("activePlayer", id).apply()
    }

    fun add(name: String): Long {
        val id = names.last().first + 1
        prefs.edit().putString("player:$id", name).apply()
        return id
    }

    fun rename(name: String) { prefs.edit().putString("player:$active", name).apply() }

    fun current() = prefs.getString("${prefix}current", null)?.let { Record.decode(it).restore() } ?: Match(13, Rival.FIRST)
    fun save(match: Match) { prefs.edit().putString("${prefix}current", match.record().encode()).apply() }
    fun archive(previous: Record, next: Match) {
        val editor = prefs.edit().putString("${prefix}current", next.record().encode())
        if (previous.moves.isNotEmpty()) editor.putString("${prefix}game:${previous.started}", previous.encode())
        editor.apply()
    }
    fun games() = prefs.all.entries.filter { it.key.startsWith("${prefix}game:") }
        .map { Record.decode(it.value as String) }.sortedByDescending { it.started }

    fun progress(date: LocalDate) = prefs.getString("${prefix}puzzle:$date", null)?.let(Attempt::decode) ?: Attempt()
    fun save(date: LocalDate, attempt: Attempt) {
        prefs.edit().putString("${prefix}puzzle:$date", attempt.encode()).apply()
    }
    fun history() = prefs.all.entries.filter { it.key.startsWith("${prefix}puzzle:") }.map {
        LocalDate.parse(it.key.substringAfterLast(':')) to Attempt.decode(it.value as String)
    }.sortedByDescending { it.first }
}

internal data class Attempt(val first: Boolean? = null, val hinted: Boolean = false, val solved: Boolean = false,
                            val needsReview: Boolean = false) {
    fun hint() = copy(hinted = true, needsReview = true)
    fun answer(correct: Boolean, usedHint: Boolean = false) =
        copy(first = first ?: correct, solved = solved || correct, needsReview = !correct || usedHint)
    fun encode() = "${first ?: ""}|$hinted|$solved|$needsReview"
    companion object {
        fun decode(text: String): Attempt {
            val fields = text.split('|')
            return Attempt(fields[0].toBooleanStrictOrNull(), fields[1].toBoolean(), fields[2].toBoolean(), fields[3].toBoolean())
        }
    }
}

/** Original three-point eye-space drills: straight and bent shapes, with both colors to play. */
internal class LifePuzzle private constructor(val number: Int) {
    val size = 13
    val live = number % 2 == 0
    val title get() = if (live) "黑先：讓標記的黑棋做活" else "白先：吃掉標記的黑棋"
    private val layout = number / 2
    private val bent = layout % 2 != 0
    private val vertical = layout % 4 >= 2
    private val x = 2 + layout % 3 * 2
    private val y = 2 + layout / 3
    private fun point(a: Int, b: Int) = if (vertical) (y + a) * size + x + b else (y + b) * size + x + a
    val answer = point(1, 1)
    val ends = intArrayOf(point(0, 1), if (bent) point(1, 2) else point(2, 1))
    private val width = if (bent) 4 else 5
    private val height = if (bent) 4 else 3
    val window = BoardWindow.around(size, point(-2, -1), point(width - 1, height))
    val target = buildSet {
        for (b in 0 until height) for (a in -1 until width - 1) {
            val p = point(a, b)
            if (p != answer && p !in ends) add(p)
        }
    }

    fun board(): Game {
        val stones = IntArray(size * size)
        for (p in target) stones[p] = 1
        for (a in -1 until width - 1) {
            stones[point(a, -1)] = 2
            stones[point(a, height)] = 2
        }
        for (b in 0 until height) {
            stones[point(-2, b)] = 2
            stones[point(width - 1, b)] = 2
        }
        return Game(size, setup = stones, whiteFirst = !live)
    }

    fun line(move: Int): List<Int> {
        val other = if (move == ends[0]) ends[1] else ends[0]
        return if (move == answer) {
            if (live) listOf(move, -1) else listOf(move, ends[0], ends[1])
        } else if (live) listOf(move, answer, other, answer)
        else listOf(move, answer)
    }

    fun explanation(correct: Boolean) = when {
        correct && live -> "中間一手把空間分成兩眼；白棋不能填任何一眼。"
        correct -> "白先佔中間，黑棋無法分成兩眼；白填最後一口氣就吃掉整串。"
        live -> "黑沒有先分成兩眼，白搶到中間，再填最後一口氣就能吃黑。"
        else -> "白沒有先佔中間，黑可以反吃入侵的白棋，做出兩眼。"
    }

    companion object {
        const val COUNT = 30
        fun forDate(date: LocalDate) = LifePuzzle(Math.floorMod(date.toEpochDay(), COUNT.toLong()).toInt())
    }
}

internal data class CaptureLesson(val ply: Int, val point: Int, val stones: Set<Int>) {
    companion object {
        fun from(record: Record): CaptureLesson? {
            val game = Game(record.size, record.handicap)
            var best: CaptureLesson? = null
            for ((i, p) in record.moves.withIndex()) {
                val before = game.board
                val color = game.turn
                check(game.play(p))
                if (color != 2 || p < 0) continue
                val captured = before.indices.filter { before[it] == 1 && game.board[it] == 0 }
                if (captured.size > (best?.stones?.size ?: 0)) best = CaptureLesson(i, p, captured.toSet())
            }
            return best
        }
    }
}
