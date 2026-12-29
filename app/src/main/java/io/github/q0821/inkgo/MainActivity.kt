package io.github.q0821.inkgo

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.Toast
import java.io.IOException
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val players by lazy { Players(getSharedPreferences("games", MODE_PRIVATE)) }
    private val gnu by lazy { GnuGo(applicationInfo.nativeLibraryDir) }
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var ui: InkLayout
    private lateinit var match: Match
    private var thinking = false
    private var generation = 0
    private var review: Record? = null
    private var replay: Game? = null
    private var lesson: CaptureLesson? = null
    private var trial: Game? = null
    private var trialFeedback: String? = null
    private var puzzleDate: LocalDate? = null
    private var puzzle: LifePuzzle? = null
    private var puzzleBoard: Game? = null
    private var puzzleLine = emptyList<Int>()
    private var puzzleHint = false
    private var puzzleStatus: String? = null
    private var exporting: String? = null
    private val game get() = match.game
    private val sizes = listOf(9, 13, 19)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        exporting = state?.getString("export")
        match = players.current()
        ui = InkLayout(this)
        setContentView(ui)
        ui.board.onPoint = { p ->
            if (puzzle != null) answerPuzzle(p)
            else if (trial != null) tryLesson(p)
            else when (match.stage) {
                Stage.PLAY -> play(p)
                Stage.COUNT -> { match.mark(p); update() }
                Stage.RESULT -> Unit
            }
        }
        ui.sizeMenu.setOnClickListener { selectSize() }
        ui.rivalMenu.setOnClickListener { selectRival() }
        ui.library.setOnClickListener { library() }
        ui.players.setOnClickListener { selectPlayer() }
        ui.daily.setOnClickListener { learningMenu() }
        update()
    }

    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    }

    private fun selectSize() {
        AlertDialog.Builder(this).setTitle("棋盤大小")
            .setSingleChoiceItems(sizes.map { "$it 路" }.toTypedArray(), sizes.indexOf(game.size)) { dialog, i ->
                dialog.dismiss()
                if (sizes[i] != game.size) newGame(sizes[i])
            }.setNegativeButton("取消", null).show()
    }

    private fun selectRival() {
        val options = Rival.values()
        AlertDialog.Builder(this).setTitle("對手與難度")
            .setSingleChoiceItems(options.map { "${it.title}　${it.detail}" }.toTypedArray(), match.rival.ordinal) { dialog, i ->
                dialog.dismiss()
                match.rival = options[i]
                update()
            }.setNegativeButton("取消", null).show()
    }

    private fun newGame(size: Int) {
        val options = listOf(0) + (2..9)
        var handicap = game.handicap
        AlertDialog.Builder(this).setTitle("$size 路新局 · 選擇讓子")
            .setSingleChoiceItems(options.map { if (it == 0) "不讓子 · 黑棋先下" else "讓 $it 子 · 白棋先下" }
                .toTypedArray(), options.indexOf(handicap)) { _, i -> handicap = options[i] }
            .setPositiveButton("開始新局") { _, _ ->
                val previous = match.record()
                match = Match(size, match.rival, handicap = handicap)
                players.archive(previous, match)
                update()
            }.setNegativeButton("取消", null).show()
    }

    private fun play(point: Int) {
        if (thinking || review != null) return
        if (!match.play(point)) {
            ui.message("${coordinate(point, game.size)} 不能落子", if (game.board[point] != 0) "此處已有棋子" else "不能自殺或重複先前的盤面")
            return
        }
        update()
    }

    private fun update() {
        players.save(match)
        thinking = match.computerTurn
        draw()
        if (!thinking) return
        val ticket = ++generation
        val record = match.record()
        worker.execute {
            // Only the main thread changes the live match. A cancelled analysis cannot play into a new game.
            val level = record.rival.engineLevel
            val next = if (level != null) {
                try {
                    gnu.move(record, cacheDir, level)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return@execute
                } catch (_: IOException) {
                    null
                }
            } else record.restore().game.chooseMove(when (record.rival) {
                Rival.TACTIC -> 2
                Rival.ADVANCED -> 3
                Rival.EASY -> 1
                else -> 0
            })
            runOnUiThread {
                if (ticket != generation) return@runOnUiThread
                thinking = false
                if (next != null && match.play(next)) update() else {
                    draw()
                    ui.message("未能取得回棋", "請重試、開新局，或點上方更換對手。")
                }
            }
        }
    }

    private fun undo() {
        generation++
        if (thinking) gnu.stop()
        match.undo()
        update()
    }

    private fun draw() {
        val stage = match.stage
        val score = if (stage == Stage.PLAY) null else game.score(match.dead)
        val turns = game.moves.size
        ui.header(game.size, match.rival, review = false)
        ui.learning(players.name, !thinking)
        ui.rivalMenu.isEnabled = !thinking && stage == Stage.PLAY
        ui.sizeMenu.isEnabled = !thinking
        ui.library.isEnabled = !thinking && !match.computerTurn
        ui.board.render(game, score, match.dead, stage == Stage.COUNT || (stage == Stage.PLAY && !match.computerTurn))
        ui.stats(game, score, "$turns 手")
        if (score != null) {
            val totals = "黑 ${score.black}　白 ${score.white}（含貼目 ${game.komi}）"
            if (stage == Stage.RESULT) {
                ui.message(score.result(), "$totals　死子 ${match.dead.size} 顆")
                val record = match.record()
                val highlight = CaptureLesson.from(record)
                ui.actions("重新算地" to { match.count(); update() }, "覆盤" to { openReview(record) },
                    "看一手" to highlight?.let { step -> { openReview(record, step) } },
                    "新局" to { newGame(game.size) }, primary = 2)
            } else {
                ui.message(totals, "自動估算，叉號為死子。點棋串修正，目前 ${match.dead.size} 顆。")
                ui.actions("續弈" to { match.resume(); update() }, "判勝負" to { match.confirm(); update() }, primary = 1)
            }
            return
        }
        val last = game.moves.lastOrNull()?.let { (if (game.turn == 2) "黑" else "白") + " ${coordinate(it, game.size)}　" }.orEmpty()
        val who = if (game.turn == 1) "輪到黑棋" else "輪到白棋"
        val help = if (game.handicap > 0) {
            val player = if (match.rival == Rival.PAIR) "" else "你執黑。"
            "${player}讓 ${game.handicap} 子，白貼 ${game.komi} 目。虛手＝不落子，連續兩次即結算。"
        } else when (match.rival) {
            Rival.FIRST -> "你執黑。虛手＝這手不落子；白棋也會虛手並結算。"
            Rival.PAIR -> "虛手＝這手不落子；雙方連續虛手即結算。"
            else -> "你執黑，白貼 ${game.komi} 目。虛手＝不落子，連續兩次即結算。"
        }
        ui.message(last + if (thinking) "${match.rival.title} 思考中" else who, help)
        val undoAction = if (match.canUndo) ::undo else null
        if (match.computerTurn && !thinking) {
            ui.actions("悔棋" to undoAction, "重試" to ::update, "新局" to { newGame(game.size) })
            return
        }
        ui.actions("悔棋" to undoAction,
            "虛手" to if (thinking) null else { -> play(-1) },
            "算地" to if (thinking || 1 !in game.board || 2 !in game.board) null else { -> match.count(); update() },
            "新局" to if (thinking) null else { -> newGame(game.size) })
    }

    private fun selectPlayer() {
        val names = players.names
        AlertDialog.Builder(this).setTitle("本機玩家")
            .setSingleChoiceItems(names.map { it.second }.toTypedArray(), names.indexOfFirst { it.first == players.active }) { dialog, i ->
                dialog.dismiss()
                switchPlayer(names[i].first)
            }.setNeutralButton("修改名字") { _, _ -> editPlayer(false) }
            .setPositiveButton("新增玩家") { _, _ -> editPlayer(true) }
            .setNegativeButton("取消", null).show()
    }

    private fun editPlayer(add: Boolean) {
        val name = EditText(this).apply {
            hint = "玩家名稱"
            setSingleLine(true)
            if (!add) setText(players.name)
        }
        val dialog = AlertDialog.Builder(this).setTitle(if (add) "新增玩家" else "修改名字")
            .setView(name).setPositiveButton("儲存", null).setNegativeButton("取消", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = name.text.toString().trim()
            if (text.isEmpty()) {
                name.error = "請輸入名稱"
            } else {
                if (add) switchPlayer(players.add(text))
                else { players.rename(text); draw() }
                dialog.dismiss()
            }
        }
    }

    private fun switchPlayer(id: Long) {
        if (id == players.active) return
        generation++
        players.select(id)
        match = players.current()
        update()
    }

    private fun learningMenu() {
        val today = LocalDate.now()
        val progress = players.progress(today)
        val state = when {
            progress.solved -> "已解答"
            progress.first != null || progress.hinted -> "練習中"
            else -> "未開始"
        }
        AlertDialog.Builder(this).setTitle("每日死活 · ${players.name}")
            .setItems(arrayOf("今日一題 · $state", "練習紀錄", "再練一次")) { _, i ->
                if (i == 0) openPuzzle(today) else puzzleHistory(reviewOnly = i == 2)
            }.setNegativeButton("返回", null).show()
    }

    private fun puzzleHistory(reviewOnly: Boolean) {
        val entries = players.history().filter { !reviewOnly || it.second.needsReview }
        val builder = AlertDialog.Builder(this).setTitle(if (reviewOnly) "再練一次" else "練習紀錄")
            .setNegativeButton("返回", null)
        if (entries.isEmpty()) builder.setMessage(if (reviewOnly) "沒有待複習的題目。" else "還沒有練習紀錄。")
        else builder.setItems(entries.map { (date, progress) ->
            val first = when (progress.first) {
                true -> "一次答對"
                false -> "第一次答錯"
                null -> "尚未作答"
            }
            "$date　$first${if (progress.hinted) "・用過提示" else ""}${if (progress.solved) "・已解答" else ""}"
        }.toTypedArray()) { _, i -> openPuzzle(entries[i].first) }
        builder.show()
    }

    private fun openPuzzle(date: LocalDate) {
        puzzleDate = date
        puzzle = LifePuzzle.forDate(date)
        puzzleBoard = puzzle!!.board()
        puzzleLine = emptyList()
        puzzleHint = false
        puzzleStatus = null
        ui.sizeMenu.isEnabled = false
        ui.rivalMenu.isEnabled = false
        ui.library.isEnabled = true
        ui.library.setOnClickListener { closePuzzle() }
        drawPuzzle()
    }

    private fun answerPuzzle(point: Int) {
        val question = puzzle ?: return
        val board = puzzleBoard ?: return
        if (puzzleLine.isNotEmpty()) return
        if (point != question.answer && point !in question.ends) {
            puzzleStatus = "請在圈起的棋串內落子。"
        } else {
            check(board.play(point))
            val correct = point == question.answer
            val date = requireNotNull(puzzleDate)
            players.save(date, players.progress(date).answer(correct, usedHint = puzzleHint))
            puzzleLine = question.line(point)
            puzzleStatus = if (correct) "答對了" else "這手不行"
            puzzleHint = false
        }
        drawPuzzle()
    }

    private fun drawPuzzle() {
        val question = requireNotNull(puzzle)
        val board = requireNotNull(puzzleBoard)
        val date = requireNotNull(puzzleDate)
        val answered = puzzleLine.isNotEmpty()
        ui.header(board.size, match.rival, review = true)
        ui.learning(players.name, false, question.title)
        ui.stats(board, null, "${date.monthValue}/${date.dayOfMonth}・第 ${question.number + 1} 題")
        ui.board.render(board, null, emptySet(), !answered, question.target,
            focusPoint = if (puzzleHint) question.answer else -1, window = question.window)
        val detail = if (answered) question.explanation(puzzleLine.first() == question.answer)
            else if (puzzleHint) "想想中間一點：落子後會留下幾個眼？"
            else "圈起的是目標棋串，請在它的空間內選一點。"
        ui.message(puzzleStatus ?: if (players.progress(date).solved) "已完成・可再練" else "開始作答", detail)
        if (answered) {
            val hasNext = board.moves.size < puzzleLine.size
            ui.actions("重練" to { openPuzzle(date) }, "看下一手" to if (hasNext) { ->
                val next = puzzleLine[board.moves.size]
                val who = if (board.turn == 1) "黑" else "白"
                check(board.play(next))
                puzzleStatus = "$who ${coordinate(next, board.size)}"
                drawPuzzle()
            } else null, "返回" to ::closePuzzle, primary = if (hasNext) 1 else -1)
        } else {
            ui.actions("提示" to {
                players.save(date, players.progress(date).hint())
                puzzleHint = true
                drawPuzzle()
            }, "返回" to ::closePuzzle)
        }
    }

    private fun closePuzzle() {
        puzzle = null
        puzzleBoard = null
        puzzleDate = null
        ui.library.setOnClickListener { library() }
        draw()
    }

    private fun library() {
        val all = listOf(match.record()) + players.games()
        val format = SimpleDateFormat("MM/dd HH:mm", Locale.TAIWAN)
        val items = all.mapIndexed { i, r ->
            val whenPlayed = if (i == 0) "目前棋局" else format.format(Date(r.started))
            val handicap = if (r.handicap == 0) "" else "讓 ${r.handicap} 子　"
            "$whenPlayed　${r.size} 路　${r.rival.title}　$handicap${r.moves.size} 手"
        }
        AlertDialog.Builder(this).setTitle("棋譜 · 選擇一局覆盤")
            .setItems(items.toTypedArray()) { _, i -> openReview(all[i]) }
            .setNeutralButton("關於墨棋") { _, _ -> about() }.setNegativeButton("返回", null).show()
    }

    private fun openReview(record: Record, highlight: CaptureLesson? = null) {
        review = record
        lesson = highlight
        replay = Game(record.size, record.handicap)
        ui.learning(players.name, false, visible = false)
        ui.sizeMenu.isEnabled = false
        ui.rivalMenu.isEnabled = false
        ui.library.setOnClickListener { closeReview() }
        seek(highlight?.ply ?: 0)
    }

    private fun seek(change: Int) {
        val record = review ?: return
        val board = replay ?: return
        val cursor = (board.moves.size + change).coerceIn(0, record.moves.size)
        while (board.moves.size > cursor) board.undo()
        while (board.moves.size < cursor) check(board.play(record.moves[board.moves.size]))
        ui.header(board.size, record.rival, review = true)
        ui.stats(board, null, "$cursor / ${record.moves.size} 手")
        val step = lesson
        if (step != null && (cursor == step.ply || cursor == step.ply + 1)) {
            val before = cursor == step.ply
            ui.board.render(board, null, emptySet(), false, if (before) step.stones else emptySet(), step.point)
            val place = coordinate(step.point, board.size)
            ui.message(if (before) "看一手・黑棋剩一口氣" else "白 $place 吃掉 ${step.stones.size} 顆黑棋",
                if (before) "方框 $place 是圈起棋串最後一口氣。" else "落子佔了最後一口氣，所以黑棋被提走。")
            ui.actions((if (before) "看白棋吃子" to { seek(1) } else "回到被吃前" to { seek(-1) }),
                "試另一手" to if (step.ply > 0) { -> beginTrial() } else null,
                "完整覆盤" to { lesson = null; seek(0) }, "返回" to ::closeReview)
            return
        }
        ui.board.render(board, null, emptySet(), false)
        val last = board.moves.lastOrNull()?.let { (if (board.turn == 2) "黑" else "白") + " ${coordinate(it, board.size)}" }
        val opening = if (record.handicap == 0) "開局" else "開局 · 讓 ${record.handicap} 子"
        ui.message("覆盤　${last ?: opening}", "可用機身翻頁鍵逐手查看，按右上角返回棋局。")
        ui.actions("開局" to if (cursor == 0) null else { -> seek(-cursor) },
            "上一手" to if (cursor == 0) null else { -> seek(-1) },
            "下一手" to if (cursor == record.moves.size) null else { -> seek(1) },
            "匯出" to { export(record) })
    }

    private fun beginTrial() {
        val record = requireNotNull(review)
        val step = requireNotNull(lesson)
        val board = Game(record.size, record.handicap)
        for (i in 0 until step.ply - 1) check(board.play(record.moves[i]))
        trial = board
        trialFeedback = null
        drawTrial()
    }

    private fun tryLesson(point: Int) {
        val board = requireNotNull(trial)
        val step = requireNotNull(lesson)
        if (trialFeedback != null || !board.play(point)) return
        val threatened = step.stones.count { board.board[it] == 1 }
        val originalThreat = board.play(step.point)
        val taken = threatened - step.stones.count { board.board[it] == 1 }
        trialFeedback = when {
            !originalThreat -> "這次白棋不能下原本的吃子點。"
            taken == 0 -> "白下原本那一點，但這次沒有吃到這串。"
            else -> "白下原本那一點，仍吃了 $taken 顆。"
        }
        drawTrial()
    }

    private fun drawTrial() {
        val board = requireNotNull(trial)
        val step = requireNotNull(lesson)
        ui.stats(board, null, "${board.moves.size} 手")
        ui.board.render(board, null, emptySet(), trialFeedback == null, step.stones,
            if (trialFeedback == null) -1 else step.point)
        ui.message("試另一手・黑先", trialFeedback ?: "試著接出去或多留一口氣；不會改原棋譜。")
        ui.actions("重試" to ::beginTrial, "回講解" to {
            trial = null
            seek(step.ply - requireNotNull(replay).moves.size)
        }, "返回" to ::closeReview)
    }

    private fun closeReview() {
        review = null
        replay = null
        lesson = null
        trial = null
        ui.library.setOnClickListener { library() }
        draw()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_PAGE_UP -> -1
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> 1
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !thinking &&
            !match.computerTurn && puzzle == null && trial == null) {
            if (review == null) openReview(match.record())
            seek(direction)
        }
        return true
    }

    private fun export(record: Record) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/x-go-sgf").putExtra(Intent.EXTRA_TITLE, "InkGo-${record.started}.sgf")
        exporting = record.sgf()
        try {
            startActivityForResult(intent, 1)
        } catch (_: android.content.ActivityNotFoundException) {
            exporting = null
            toast("裝置沒有可儲存檔案的系統選擇器")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1) return
        val text = exporting ?: return
        exporting = null
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val stream = contentResolver.openOutputStream(uri) ?: throw IOException()
            stream.bufferedWriter().use { it.write(text) }
            toast("已匯出 SGF 棋譜")
        } catch (_: IOException) { toast("無法儲存棋譜，請選擇其他位置") }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun about() {
        AlertDialog.Builder(this).setTitle("墨棋 · InkGo")
            .setMessage("純離線對弈。數子法，不讓子時白貼 7.5 目，讓子時白貼 0.5 目。死子為估算，可在算地時修正。\n\n墨棋 © 2026 q0821，依 GPL 第 3 版授權，不附任何擔保。原始碼：github.com/q0821/inkgo\n\nGNU Go 3.8 © Free Software Foundation, Inc. 以獨立程序執行，依 GPLv3 或更新版本提供。引擎原始碼及建置腳本已放在 APK 的 assets 目錄。")
            .setNeutralButton("GPL 授權") { _, _ ->
                val license = assets.open("GNU-Go-COPYING.txt").bufferedReader().use { it.readText() }
                AlertDialog.Builder(this).setMessage(license).setPositiveButton("關閉", null).show()
            }.setPositiveButton("關閉", null).show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("export", exporting)
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Android 11 back action")
    override fun onBackPressed() {
        if (puzzle != null) closePuzzle() else if (review != null) closeReview() else super.onBackPressed()
    }

    override fun onDestroy() {
        generation++
        worker.shutdownNow()
        gnu.stop()
        super.onDestroy()
    }
}
