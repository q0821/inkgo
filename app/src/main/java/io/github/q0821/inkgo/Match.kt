package io.github.q0821.inkgo

import kotlin.math.abs

enum class Rival(val title: String, val detail: String, val engineLevel: Int? = null) {
    FIRST("落子練習", "練習連接與吃子"),
    EASY("吃子練習", "主動吃子與救子"),
    TACTIC("攻防練習", "預讀三手，練習吃子與救子"),
    ADVANCED("攻防進階", "預讀六手，練習吃子與救子"),
    PRACTICE("實戰練習", "用 GNU Go 練習全盤攻防", engineLevel = 4),
    GNU("熟手對弈", "GNU Go 離線引擎", engineLevel = 10),
    PAIR("雙人對弈", "輪流落子")
}

enum class Stage { PLAY, COUNT, RESULT }

fun coordinate(p: Int, size: Int): String = if (p < 0) "虛手" else
    "ABCDEFGHJKLMNOPQRST"[p % size].toString() + (size - p / size)

fun Score.result() = (if (black > white) "黑勝 " else "白勝 ") + "${abs(black - white)} 目"

class Match(size: Int, var rival: Rival, val started: Long = System.currentTimeMillis(), handicap: Int = 0,
            val playWhite: Boolean = false) {
    val game = Game(size, handicap)
    var stage = Stage.PLAY
        private set
    val dead = mutableSetOf<Int>()
    private val computerColor get() = if (playWhite) 1 else 2
    val computerTurn get() = stage == Stage.PLAY && rival != Rival.PAIR && game.turn == computerColor
    val hasHumanTurn get() = game.moves.size >
        (if (rival != Rival.PAIR && colorAt(game.handicap, 0) == computerColor) 1 else 0)
    val canUndo get() = stage == Stage.PLAY && hasHumanTurn

    fun play(point: Int): Boolean {
        if (stage != Stage.PLAY || !game.play(point)) return false
        if (game.ended) {
            dead.addAll(game.estimateDead())
            stage = Stage.RESULT
        }
        return true
    }

    fun count() {
        if (stage == Stage.PLAY) dead.addAll(game.estimateDead())
        stage = Stage.COUNT
    }

    fun mark(p: Int) {
        if (stage != Stage.COUNT) return
        val group = game.group(p)
        if (p in dead) group.forEach { dead.remove(it) }
        else group.forEach { dead.add(it) }
    }

    fun confirm() {
        if (stage == Stage.COUNT) stage = Stage.RESULT
    }

    fun resume() {
        if (game.ended) {
            game.undo()
            game.undo()
        }
        dead.clear()
        stage = Stage.PLAY
    }

    fun undo() {
        if (!canUndo) return
        if (game.undo() && computerTurn) game.undo()
    }

    fun record() = Record(started, game.size, rival, game.moves.toList(), stage, dead.toSet(), game.handicap, playWhite)
}

// Replay from the fixed opening restores ko, capture totals and turn.
data class Record(val started: Long, val size: Int, val rival: Rival, val moves: List<Int>,
                  val stage: Stage, val dead: Set<Int>, val handicap: Int = 0, val playWhite: Boolean = false) {
    fun restore(): Match {
        val match = Match(size, rival, started, handicap, playWhite)
        for (move in moves) require(match.play(move))
        require(!match.game.ended || stage != Stage.PLAY)
        if (stage != Stage.PLAY) {
            match.count()
            match.dead.clear()
            match.dead.addAll(dead.filter { it in match.game.board.indices && match.game.board[it] != 0 })
            if (stage == Stage.RESULT) match.confirm()
        }
        return match
    }

    fun encode() = listOf(started, size, rival.name, stage.name, moves.joinToString(","),
        dead.joinToString(","), handicap, playWhite).joinToString("|")

    fun sgf() = buildString {
        append("(;GM[1]FF[4]CA[UTF-8]AP[InkGo:1]SZ[$size]RU[Chinese]KM[${komiFor(handicap)}]")
        fun point(p: Int) { append('a' + p % size).append('a' + p / size) }
        if (handicap > 0) {
            append("HA[$handicap]PL[W]AB")
            for (p in handicapStones(size, handicap)) { append('['); point(p); append(']') }
        }
        if (stage == Stage.RESULT) {
            val score = restore().game.score(dead)
            append(if (score.black > score.white) "RE[B+" else "RE[W+")
            append(abs(score.black - score.white)).append(']')
        }
        moves.forEachIndexed { index, p ->
            append(if (colorAt(handicap, index) == 1) ";B[" else ";W[")
            if (p >= 0) point(p)
            append(']')
        }
        if (dead.isNotEmpty()) {
            append("MA")
            for (p in dead.sorted()) { append('['); point(p); append(']') }
        }
        append(')')
    }

    companion object {
        fun decode(text: String): Record {
            val parts = text.split('|')
            fun points(i: Int) = if (parts[i].isEmpty()) emptyList() else parts[i].split(',').map(String::toInt)
            return Record(parts[0].toLong(), parts[1].toInt(), Rival.valueOf(parts[2]),
                points(4), Stage.valueOf(parts[3]), points(5).toSet(), parts.getOrNull(6)?.toInt() ?: 0,
                parts.getOrNull(7) == "true")
        }
    }
}
