package io.github.q0821.inkgo

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("games", MODE_PRIVATE) }
    private val gnu by lazy { GnuGo(applicationInfo.nativeLibraryDir) }
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var ui: InkLayout
    private lateinit var match: Match
    private var thinking = false
    private var generation = 0
    private var review: Record? = null
    private var replay: Game? = null
    private var exporting: String? = null
    private val game get() = match.game
    private val sizes = listOf(9, 13, 19)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        exporting = state?.getString("export")
        match = prefs.getString("current", null)?.let { Record.decode(it).restore() } ?: Match(9, Rival.FIRST)
        ui = InkLayout(this)
        setContentView(ui)
        ui.board.onPoint = { p ->
            when (match.stage) {
                Stage.PLAY -> play(p)
                Stage.COUNT -> { match.mark(p); update() }
                Stage.RESULT -> Unit
            }
        }
        ui.sizeMenu.setOnClickListener { selectSize() }
        ui.rivalMenu.setOnClickListener { selectRival() }
        ui.library.setOnClickListener { library() }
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
        fun start() {
            val previous = match.record()
            match = Match(size, match.rival)
            if (previous.moves.isNotEmpty()) prefs.edit()
                .putString("game:${previous.started}", previous.encode())
                .putString("current", match.record().encode()).apply()
            update()
        }
        if (game.moves.isEmpty()) return start()
        AlertDialog.Builder(this).setTitle("開始 $size 路新局？")
            .setMessage("這局會保存在棋譜，可隨時覆盤。")
            .setPositiveButton("開始新局") { _, _ -> start() }.setNegativeButton("取消", null).show()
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
        prefs.edit().putString("current", match.record().encode()).apply()
        thinking = match.computerTurn
        draw()
        if (!thinking) return
        val ticket = ++generation
        val record = match.record()
        worker.execute {
            // Only the main thread changes the live match. A cancelled analysis cannot play into a new game.
            val next = if (record.rival == Rival.GNU) {
                try {
                    gnu.move(record, cacheDir)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return@execute
                } catch (_: IOException) {
                    null
                }
            } else record.restore().game.chooseMove(record.rival.ordinal)
            runOnUiThread {
                if (ticket != generation) return@runOnUiThread
                thinking = false
                if (next != null && match.play(next)) update() else {
                    draw()
                    ui.message("未能取得回棋", "請重試、悔棋，或點上方更換對手。")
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
        ui.sizeMenu.text = "${game.size} 路"
        ui.sizeMenu.contentDescription = "棋盤，${game.size} 路"
        ui.rivalMenu.text = match.rival.title
        ui.rivalMenu.contentDescription = "對手與難度，${match.rival.title}"
        ui.rivalMenu.isEnabled = !thinking && stage == Stage.PLAY
        ui.sizeMenu.isEnabled = !thinking
        ui.library.isEnabled = !thinking && !match.computerTurn
        ui.board.render(game, score, match.dead, stage == Stage.COUNT || (stage == Stage.PLAY && !match.computerTurn))
        ui.stats(game, score, "$turns 手")
        if (score != null) {
            val totals = "黑 ${score.black}　白 ${score.white}（含貼目 7.5）"
            if (stage == Stage.RESULT) {
                ui.message(score.result(), "$totals　死子 ${match.dead.size} 顆")
                ui.actions("重新算地" to { match.count(); update() }, "覆盤" to { openReview(match.record()) },
                    "新局" to { newGame(game.size) }, primary = 2)
            } else {
                ui.message(totals, "自動估算，叉號為死子。點棋串修正，目前 ${match.dead.size} 顆。")
                ui.actions("續弈" to { match.resume(); update() }, "判勝負" to { match.confirm(); update() }, primary = 1)
            }
            return
        }
        val last = game.moves.lastOrNull()?.let { (if (game.turn == 2) "黑" else "白") + " ${coordinate(it, game.size)}　" }.orEmpty()
        val who = if (game.turn == 1) "輪到黑棋" else "輪到白棋"
        val help = when (match.rival) {
            Rival.FIRST -> "你執黑。練習連接與吃子，虛手後白棋也會虛手。"
            Rival.PAIR -> "黑白輪流落子，雙方連續虛手即結算。"
            else -> "你執黑，白貼 7.5 目。雙方連續虛手即結算。"
        }
        ui.message(last + if (thinking) "${match.rival.title} 思考中" else who, help)
        if (match.computerTurn && !thinking) {
            ui.actions("悔棋" to ::undo, "重試" to ::update)
            return
        }
        ui.actions("悔棋" to if (turns == 0) null else ::undo,
            "虛手" to if (thinking) null else { -> play(-1) },
            "算地" to if (thinking || 1 !in game.board || 2 !in game.board) null else { -> match.count(); update() },
            "新局" to if (thinking) null else { -> newGame(game.size) })
    }

    private fun library() {
        val records = prefs.all.filterKeys { it.startsWith("game:") }.values
            .map { Record.decode(it as String) }.sortedByDescending { it.started }
        val all = listOf(match.record()) + records
        val format = SimpleDateFormat("MM/dd HH:mm", Locale.TAIWAN)
        val items = all.mapIndexed { i, r ->
            val whenPlayed = if (i == 0) "目前棋局" else format.format(Date(r.started))
            "$whenPlayed　${r.size} 路　${r.rival.title}　${r.moves.size} 手"
        }
        AlertDialog.Builder(this).setTitle("棋譜 · 選擇一局覆盤")
            .setItems(items.toTypedArray()) { _, i -> openReview(all[i]) }
            .setNeutralButton("關於墨棋") { _, _ -> about() }.setNegativeButton("返回", null).show()
    }

    private fun openReview(record: Record) {
        review = record
        replay = record.restore().game
        ui.sizeMenu.isEnabled = false
        ui.rivalMenu.isEnabled = false
        ui.library.text = "返回"
        ui.library.setOnClickListener { closeReview() }
        seek(0)
    }

    private fun seek(change: Int) {
        val record = review ?: return
        val board = replay ?: return
        val cursor = (board.moves.size + change).coerceIn(0, record.moves.size)
        while (board.moves.size > cursor) board.undo()
        while (board.moves.size < cursor) check(board.play(record.moves[board.moves.size]))
        ui.sizeMenu.text = "${board.size} 路"
        ui.rivalMenu.text = record.rival.title
        ui.rivalMenu.contentDescription = "覆盤對手，${record.rival.title}"
        ui.sizeMenu.contentDescription = "覆盤棋盤，${board.size} 路"
        ui.stats(board, null, "$cursor / ${record.moves.size} 手")
        ui.board.render(board, null, emptySet(), false)
        val last = board.moves.lastOrNull()?.let { (if (board.turn == 2) "黑" else "白") + " ${coordinate(it, board.size)}" }
        ui.message("覆盤　${last ?: "開局"}", "可用機身翻頁鍵逐手查看，按右上角返回棋局。")
        ui.actions("開局" to if (cursor == 0) null else { -> seek(-cursor) },
            "上一手" to if (cursor == 0) null else { -> seek(-1) },
            "下一手" to if (cursor == record.moves.size) null else { -> seek(1) },
            "匯出" to { export(record) })
    }

    private fun closeReview() {
        review = null
        replay = null
        ui.library.text = "棋譜"
        ui.library.setOnClickListener { library() }
        draw()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_PAGE_UP -> -1
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> 1
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !thinking && !match.computerTurn) {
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
            .setMessage("純離線對弈。數子法，白貼 7.5 目。死子為估算，可在算地時修正。\n\nGNU Go 3.8 © Free Software Foundation, Inc. 以獨立程序執行，依 GPLv3 或更新版本提供，不附任何擔保。原始碼及建置腳本已放在 APK 的 assets 目錄。")
            .setNeutralButton("GNU Go 授權") { _, _ ->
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
        if (review != null) closeReview() else super.onBackPressed()
    }

    override fun onDestroy() {
        generation++
        worker.shutdownNow()
        gnu.stop()
        super.onDestroy()
    }
}
