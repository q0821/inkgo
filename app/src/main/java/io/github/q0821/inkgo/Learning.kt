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

    fun savedGame(id: Long = active) = prefs.getString("p:$id:current", null)?.let(Record::decode)
    fun current() = savedGame()?.restore() ?: Match(13, Rival.FIRST)
    fun save(match: Match) { prefs.edit().putString("${prefix}current", match.record().encode()).apply() }
    fun startGame(id: Long, next: Match) {
        val previous = savedGame(id)
        val editor = prefs.edit().putLong("activePlayer", id).putString("p:$id:current", next.record().encode())
        if (previous != null && previous.moves.isNotEmpty()) {
            editor.putString("p:$id:game:${previous.started}", previous.encode())
        }
        active = id
        editor.apply()
    }
    fun games(): List<SavedGame> {
        val keyPrefix = "${prefix}game:"
        return prefs.all.mapNotNull { (key, value) ->
            if (key.startsWith(keyPrefix)) SavedGame(key.substring(keyPrefix.length).toLong(), value as String)
            else null
        }.sortedByDescending { it.started }
    }

    fun limit(key: String, id: Long = active) = prefs.getInt("p:$id:limit:$key", -1)
    fun setLimits(undo: Int, daily: Int, challenges: Int) {
        prefs.edit().putInt("${prefix}limit:undo", undo).putInt("${prefix}limit:daily", daily)
            .putInt("${prefix}limit:challenges", challenges).apply()
    }
    private fun remaining(limit: Int, key: String): Int? =
        if (limit < 0) null else (limit - prefs.getInt(key, 0)).coerceAtLeast(0)

    fun remainingGames(today: LocalDate, id: Long = active) =
        remaining(limit("daily", id), "p:$id:played:$today")

    private fun solved(today: LocalDate) = prefs.getStringSet("${prefix}solved:$today", null).orEmpty()

    private fun puzzleId(day: LocalDate?, number: Int) =
        if (number >= 0) number.toString() else "legacy:${Math.floorMod(requireNotNull(day).toEpochDay(), 30L)}"

    fun remainingChallenges(today: LocalDate): Int? {
        val limit = limit("challenges")
        return if (limit < 0) null else (limit - solved(today).size).coerceAtLeast(0)
    }

    fun canPractice(today: LocalDate, day: LocalDate?, number: Int) =
        remainingChallenges(today) != 0 || puzzleId(day, number) in solved(today)
    fun hasStarted(match: Match) = prefs.contains("${prefix}started:${match.started}")
    fun countGame(match: Match, date: LocalDate) {
        val key = "${prefix}played:$date"
        prefs.edit().putBoolean("${prefix}started:${match.started}", true)
            .putInt(key, prefs.getInt(key, 0) + 1)
            .putString("${prefix}current", match.record().encode()).apply()
    }
    fun remainingUndos(match: Match) = remaining(limit("undo"), "${prefix}undo:${match.started}")
    fun countUndo(match: Match) {
        val key = "${prefix}undo:${match.started}"
        prefs.edit().putInt(key, prefs.getInt(key, 0) + 1)
            .putString("${prefix}current", match.record().encode()).apply()
    }

    // Everyone on this device gets the same daily problem, starting at the first lesson.
    fun dailyNumber(date: LocalDate): Int {
        val start = prefs.getLong("bookStart", Long.MIN_VALUE)
        if (start != Long.MIN_VALUE) return LifePuzzle.index(LocalDate.ofEpochDay(start), date)
        prefs.edit().putLong("bookStart", date.toEpochDay()).apply()
        return 0
    }

    fun progress(date: LocalDate) = prefs.getString("${prefix}puzzle:$date", null)?.let(Attempt::decode)
    fun practice(number: Int) = prefs.getString("${prefix}practice:$number", null)?.let(Attempt::decode)
    // A previously solved puzzle can be answered incorrectly on a retry.
    fun saveAttempt(date: LocalDate?, attempt: Attempt, correctOn: LocalDate? = null) {
        val key = if (date == null) "practice:${attempt.number}" else "puzzle:$date"
        val editor = prefs.edit().putString(prefix + key, attempt.encode())
        if (correctOn != null) {
            val ids = solved(correctOn)
            val id = puzzleId(date, attempt.number)
            if (id !in ids) editor.putStringSet("${prefix}solved:$correctOn", ids + id)
        }
        editor.apply()
    }
    fun history(reviewOnly: Boolean): List<Pair<LocalDate?, Attempt>> {
        val daily = "${prefix}puzzle:"
        val practice = "${prefix}practice:"
        return prefs.all.mapNotNull { (key, value) ->
            if (!key.startsWith(daily) && !key.startsWith(practice)) return@mapNotNull null
            val attempt = Attempt.decode(value as String)
            if (reviewOnly && !attempt.needsReview) return@mapNotNull null
            val date = if (key.startsWith(daily)) LocalDate.parse(key.substring(daily.length)) else null
            date to attempt
        }.sortedWith(compareByDescending<Pair<LocalDate?, Attempt>> { it.first }.thenBy { it.second.number })
    }
}

// Opening the library doesn't need to decode every move in every game.
internal class SavedGame(val started: Long, private val encoded: String) {
    fun record() = Record.decode(encoded)
    fun summary(date: String): String {
        val fields = encoded.split('|')
        val state = if (fields[3] == Stage.RESULT.name) "已結算" else "未完局"
        val handicap = fields.getOrNull(6)?.takeUnless { it == "0" }?.let { " · 讓 $it 子" }.orEmpty()
        val moves = if (fields[4].isEmpty()) 0 else fields[4].count { it == ',' } + 1
        return "$date　$state\n${fields[1]} 路 · ${Rival.valueOf(fields[2]).title}$handicap · $moves 手"
    }
}

internal data class Attempt(val first: Boolean? = null, val hinted: Boolean = false, val solved: Boolean = false,
                            val needsReview: Boolean = false, val number: Int = -1) {
    fun hint() = copy(hinted = true, needsReview = true)
    fun answer(correct: Boolean, usedHint: Boolean = false) =
        copy(first = first ?: correct, solved = solved || correct, needsReview = !correct || usedHint)
    fun encode() = "${first ?: ""}|$hinted|$solved|$needsReview|$number"
    companion object {
        fun decode(text: String): Attempt {
            val fields = text.split('|')
            return Attempt(fields[0].toBooleanStrictOrNull(), fields[1].toBoolean(), fields[2].toBoolean(),
                fields[3].toBoolean(), fields.getOrNull(4)?.toInt() ?: -1)
        }
    }
}

internal data class CaptureLesson(val ply: Int, val point: Int, val stones: Set<Int>) {
    companion object {
        fun from(record: Record): CaptureLesson? {
            val game = Game(record.size, record.handicap)
            val learner = if (record.playWhite && record.rival != Rival.PAIR) 2 else 1
            var best: CaptureLesson? = null
            for ((i, p) in record.moves.withIndex()) {
                val before = game.board
                val color = game.turn
                check(game.play(p))
                if (color == learner || p < 0) continue
                val captured = before.indices.filter { before[it] == learner && game.board[it] == 0 }
                if (captured.size > (best?.stones?.size ?: 0)) best = CaptureLesson(i, p, captured.toSet())
            }
            return best
        }
    }
}
