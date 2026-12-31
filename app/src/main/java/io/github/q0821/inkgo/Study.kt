package io.github.q0821.inkgo

import android.app.AlertDialog
import android.os.Bundle
import java.time.LocalDate

private const val CHALLENGE_LIMIT_MESSAGE = "今天先不開新題囉！"
private const val REVIEW_MESSAGE = "可以重練今天解開的題目，或看看練習紀錄。"

/** Daily and practice results are separate, but count against the same daily allowance. */
internal class Study(private val ui: InkLayout, private val players: Players, private val exit: () -> Unit) {
    private var date: LocalDate? = null
    private lateinit var puzzle: LifePuzzle
    private lateinit var board: Game
    private lateinit var attempt: Attempt
    private var line: IntArray? = null
    private var hinted = false
    var active = false
        private set

    private fun menu(title: String) = AlertDialog.Builder(ui.context).setTitle(title).setNegativeButton("返回", null)

    fun showMenu() {
        val today = LocalDate.now()
        val attempt = players.progress(today) ?: Attempt(number = players.dailyNumber(today))
        val state = when {
            attempt.solved -> "已完成"
            attempt.first != null || attempt.hinted -> "練習中"
            else -> "未開始"
        }
        val level = if (attempt.number < 0) "舊題" else LifePuzzle.levels[attempt.number / LifePuzzle.PER_LEVEL]
        val quota = when (val remaining = players.remainingChallenges(today)) {
            null -> ""
            0 -> "\n可以重練今天解開的題目"
            else -> "\n今天還能解開 $remaining 題"
        }
        menu("每日死活 · ${players.name}$quota").setItems(arrayOf("今日一題　$level · $state", "分級練習　100 題", "再練一次", "練習紀錄")) { _, i ->
            when (i) {
                0 -> open(today, attempt)
                1 -> chooseLevel()
                else -> history(reviewOnly = i == 2)
            }
        }.show()
    }

    private fun chooseLevel() {
        val rows = LifePuzzle.levels.mapIndexed { index, level ->
            val start = index * LifePuzzle.PER_LEVEL
            "$level　${start + 1}–${start + LifePuzzle.PER_LEVEL} 題"
        }
        val dialog = menu("分級練習").setItems(rows.toTypedArray()) { _, i -> chooseProblem(i) }
        if (!active) dialog.setOnCancelListener { showMenu() }.setNegativeButton("返回") { _, _ -> showMenu() }
        dialog.show()
    }

    private fun chooseProblem(level: Int) {
        val start = level * LifePuzzle.PER_LEVEL
        val items = Array(LifePuzzle.PER_LEVEL) { i ->
            val number = start + i
            val attempt = players.practice(number)
            val state = when {
                attempt == null -> "未開始"
                attempt.needsReview -> "待複習"
                else -> "已完成"
            }
            val goal = if (puzzleBook[number][0] == 'L') "做活" else "吃棋"
            "第 ${number + 1} 題　$goal · $state"
        }
        menu("${LifePuzzle.levels[level]} · 選一題").setItems(items) { _, i -> practice(start + i) }
            .setOnCancelListener { chooseLevel() }.setNegativeButton("返回") { _, _ -> chooseLevel() }.show()
    }

    private fun practice(number: Int) = open(null, players.practice(number) ?: Attempt(number = number))

    private fun history(reviewOnly: Boolean) {
        val entries = players.history(reviewOnly)
        val dialog = menu(if (reviewOnly) "再練一次" else "練習紀錄")
            .setOnCancelListener { showMenu() }.setNegativeButton("返回") { _, _ -> showMenu() }
        if (entries.isEmpty()) dialog.setMessage(if (reviewOnly) "沒有待複習的題目。" else "從今日一題開始，這裡會記下第一次的答案。")
        else dialog.setAdapter(ui.rows(entries.size) { index ->
            val (date, attempt) = entries[index]
            val first = when (attempt.first) {
                true -> "首次答對"
                false -> "首次答錯"
                null -> "尚未作答"
            }
            val source = date?.toString() ?: "分級練習"
            val id = if (attempt.number < 0) "舊題" else "第 ${attempt.number + 1} 題"
            "$source　$id\n$first${if (attempt.hinted) " · 用過提示" else ""}${if (attempt.solved) " · 已完成" else ""}"
        }) { _, i -> open(entries[i].first, entries[i].second) }
        dialog.show()
    }

    private fun open(day: LocalDate?, result: Attempt, saved: Bundle? = null) {
        if (saved == null && !players.canPractice(LocalDate.now(), day, result.number)) {
            menu(CHALLENGE_LIMIT_MESSAGE).setMessage(REVIEW_MESSAGE).show()
            return
        }
        active = true
        date = day
        attempt = result
        puzzle = if (result.number < 0) LifePuzzle.legacy(requireNotNull(day)) else LifePuzzle.at(result.number)
        board = puzzle.board()
        hinted = saved?.getBoolean("hint") == true
        line = saved?.let { puzzle.line(it.getInt("firstMove", -1)) }
        line?.let { path -> repeat(requireNotNull(saved).getInt("step")) { check(board.play(path[it])) } }
        ui.library.setOnClickListener { close() }
        draw()
    }

    fun save(out: Bundle) {
        if (!active) return
        out.putInt("problem", attempt.number)
        out.putString("day", date?.toString())
        out.putBoolean("hint", hinted)
        line?.let { out.putInt("firstMove", it.first()) }
        out.putInt("step", board.moves.size)
    }

    fun restore(state: Bundle) {
        val number = state.getInt("problem")
        val day = state.getString("day")?.let(LocalDate::parse)
        val result = if (day != null) players.progress(day) else players.practice(number)
        open(day, result ?: Attempt(number = number), state)
    }

    fun close() {
        active = false
        exit()
    }

    fun answer(point: Int) {
        if (line != null) return
        val path = puzzle.line(point)
        if (path == null) {
            ui.message(if (board.board[point] == 0) "試試圈起來的棋串裡面" else "這裡已經有棋子了", "請選棋串裡的一個空點。")
            return
        }
        val today = LocalDate.now()
        if (!players.canPractice(today, date, attempt.number)) {
            draw()
            return
        }
        check(board.play(point))
        line = path
        val correct = point == puzzle.answer
        attempt = attempt.answer(correct, hinted)
        players.saveAttempt(date, attempt, correctOn = if (correct) today else null)
        draw()
    }

    fun step(direction: Int) {
        val path = line ?: return
        if (direction > 0 && board.moves.size < path.size) check(board.play(path[board.moves.size]))
        else if (direction < 0 && board.moves.size > 1) board.undo() else return
        draw()
    }

    fun draw() {
        val path = line
        val current = board.moves.size
        val source = date?.let { "${it.monthValue} 月 ${it.dayOfMonth} 日" } ?: "分級練習"
        val today = LocalDate.now()
        val remaining = players.remainingChallenges(today)
        val progress = if (path == null) "找出第一手" else "示範 $current / ${path.size} 手"
        val quota = remaining?.let { "　今日剩${it}題" }.orEmpty()
        ui.study(puzzle.level, puzzle.number + 1, puzzle.title, source, players.name, progress + quota)
        val canAnswer = path == null && players.canPractice(today, date, attempt.number)
        ui.board.render(board, null, emptySet(), canAnswer, puzzle.target,
            focusPoint = if (hinted && canAnswer) puzzle.answer else -1, window = puzzle.window)
        if (path == null && !canAnswer) {
            ui.message(CHALLENGE_LIMIT_MESSAGE, REVIEW_MESSAGE)
            ui.actions("返回棋局" to ::close)
            return
        }
        if (path == null) {
            val title = when {
                hinted -> "想想方框這一點"
                attempt.solved -> "再試一次，還記得要下哪裡嗎？"
                else -> "請在圈起的棋串裡落子"
            }
            ui.message(title, when {
                hinted -> puzzle.hint
                puzzle.live -> "試著留兩個分開的空位，讓對方哪一邊都吃不掉。"
                else -> "先阻止對方做出兩眼，再填掉最後一口氣。"
            })
            ui.actions("提示" to if (hinted) null else { ->
                hinted = true
                attempt = attempt.hint()
                players.saveAttempt(date, attempt)
                draw()
            }, "選題" to ::chooseLevel)
            return
        }
        val correct = path.first() == puzzle.answer
        val verdict = if (correct) "答對了" else "換一手試試"
        val who = if (board.turn == 1) "白" else "黑"
        ui.message("$verdict　$who ${coordinate(path[current - 1], puzzle.size)}", puzzle.explain(board, path))
        val advance = correct && date == null && puzzle.number + 1 < LifePuzzle.COUNT
        val lastAction: Pair<String, () -> Unit> = when {
            remaining == 0 -> "回棋局" to ::close
            advance -> "下一題" to { practice(puzzle.number + 1) }
            else -> "選題" to ::chooseLevel
        }
        val primary = when {
            current < path.size -> 2
            remaining == 0 -> 3
            !correct -> 0
            advance -> 3
            else -> -1
        }
        ui.actions("重練" to { open(date, attempt) }, "上一手" to if (current > 1) { -> step(-1) } else null,
            "下一手" to if (current < path.size) { -> step(1) } else null, lastAction, primary = primary)
    }
}
