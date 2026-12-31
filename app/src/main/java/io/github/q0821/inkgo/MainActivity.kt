package io.github.q0821.inkgo

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.IOException
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private const val DAILY_LIMIT_MESSAGE = "今天不能再開新局囉，明天再來一盤吧！"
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
    private val study by lazy {
        Study(ui, players) {
            ui.library.setOnClickListener { library() }
            draw()
        }
    }
    private var exporting: String? = null
    private val game get() = match.game
    private val sizes = listOf(9, 13, 19)
    private var brandTaps = 0
    private var lastBrandTap = 0L
    private var displayedDay = LocalDate.now()
    private val dateChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshDay()
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(dateChanges, IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        refreshDay()
    }

    override fun onStop() {
        unregisterReceiver(dateChanges)
        super.onStop()
    }

    private fun refreshDay() {
        val today = LocalDate.now()
        if (today == displayedDay) return
        displayedDay = today
        refreshLimits()
    }

    private fun refreshLimits() {
        if (study.active) study.draw() else if (review == null) draw()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        exporting = state?.getString("export")
        match = players.current()
        ui = InkLayout(this)
        setContentView(ui)
        ui.board.onPoint = { p ->
            if (study.active) study.answer(p)
            else if (trial != null) tryLesson(p)
            else when (match.stage) {
                Stage.PLAY -> play(p)
                Stage.COUNT -> if (game.board[p] != 0) { match.mark(p); update() }
                Stage.RESULT -> Unit
            }
        }
        ui.sizeMenu.setOnClickListener { selectSize() }
        ui.rivalMenu.setOnClickListener { selectRival() }
        ui.library.setOnClickListener { library() }
        ui.players.setOnClickListener { selectPlayer() }
        ui.daily.setOnClickListener { study.showMenu() }
        ui.brand.setOnClickListener {
            val now = android.os.SystemClock.uptimeMillis()
            brandTaps = if (now - lastBrandTap > 1500) 1 else brandTaps + 1
            lastBrandTap = now
            if (brandTaps == 7) {
                brandTaps = 0
                showLimits()
            }
        }
        when {
            state?.containsKey("problem") == true -> study.restore(state)
            state?.containsKey("review") == true -> {
                val record = Record.decode(requireNotNull(state.getString("review")))
                openReview(record, if (state.getBoolean("lesson")) CaptureLesson.from(record) else null)
                seek(state.getInt("cursor") - requireNotNull(replay).moves.size)
                if (state.getBoolean("trial")) {
                    beginTrial()
                    state.getInt("tried", -1).takeIf { it >= 0 }?.let(::tryLesson)
                }
            }
            else -> update()
        }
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

    private fun showLimits() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (resources.displayMetrics.density * 24).toInt()
            setPadding(inset, 0, inset, 0)
        }
        fun field(label: String, key: String): EditText {
            val field = EditText(this).apply {
                id = View.generateViewId()
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                hint = "留空＝不限"
                val limit = players.limit(key)
                if (limit >= 0) setText(limit.toString())
            }
            form.addView(TextView(this).apply { text = label; labelFor = field.id })
            form.addView(field)
            return field
        }
        val undo = field("每盤最多悔棋幾次（0＝不允許）", "undo")
        val daily = field("每天最多下幾盤（0＝不允許）", "daily")
        val challenges = field("每天最多解開幾題死活題（0＝不開新題）", "challenges")
        form.addView(TextView(this).apply {
            text = "今日一題和分級練習共用額度。答錯不算，同一天解開同一題只算一題。"
        })
        val dialog = AlertDialog.Builder(this).setTitle("玩家限制 · ${players.name}")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("儲存", null).setNegativeButton("取消", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            fun value(field: EditText): Int? {
                val text = field.text.toString().trim()
                if (text.isEmpty()) return -1
                return text.toIntOrNull()?.takeIf { it >= 0 }.also {
                    if (it == null) field.error = "請輸入非負整數，或留空"
                }
            }
            val undoLimit = value(undo) ?: return@setOnClickListener
            val dailyLimit = value(daily) ?: return@setOnClickListener
            val challengeLimit = value(challenges) ?: return@setOnClickListener
            players.setLimits(undoLimit, dailyLimit, challengeLimit)
            dialog.dismiss()
            refreshLimits()
        }
    }

    private fun newGame(requestedSize: Int? = null) {
        val profiles = players.names
        val rivals = Rival.values()
        val handicaps = listOf(0) + (2..9)
        fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        fun field(title: String, options: List<String>): Pair<LinearLayout, Spinner> {
            val spinner = Spinner(this).apply {
                id = View.generateViewId()
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, options).apply {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
                minimumHeight = dp(48)
            }
            val row = LinearLayout(this).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(TextView(this@MainActivity).apply {
                    text = title
                    textSize = 16f
                    labelFor = spinner.id
                }, LinearLayout.LayoutParams(dp(64), -2))
                addView(spinner, LinearLayout.LayoutParams(0, -2, 1f))
            }
            form.addView(row)
            return row to spinner
        }
        val (_, player) = field("玩家", profiles.map { it.second })
        val (_, size) = field("路數", sizes.map { "$it 路" })
        val (_, difficulty) = field("難度", rivals.map { it.title })
        val (_, handicap) = field("讓子", handicaps.map { if (it == 0) "不讓子" else "讓 $it 子" })
        val (colorRow, color) = field("執色", listOf("執黑", "執白"))
        val summary = TextView(this).apply {
            textSize = 14f
            setPadding(0, dp(8), 0, 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        form.addView(summary)
        var selected = profiles.indexOfFirst { it.first == players.active }
        var previous = players.savedGame(profiles[selected].first)
        fun defaults(overrideSize: Int? = null) {
            size.setSelection(sizes.indexOf(overrideSize ?: previous?.size ?: 13))
            difficulty.setSelection(previous?.rival?.ordinal ?: Rival.FIRST.ordinal)
            handicap.setSelection(handicaps.indexOf(previous?.handicap ?: 0))
            color.setSelection(if (previous?.playWhite == true) 1 else 0)
        }
        fun describeOpening() {
            val pair = rivals[difficulty.selectedItemPosition] == Rival.PAIR
            val white = color.selectedItemPosition == 1
            val stones = handicaps[handicap.selectedItemPosition]
            colorRow.visibility = if (pair) View.GONE else View.VISIBLE
            val opening = if (stones == 0) when {
                pair -> "黑棋先下。"
                white -> "你執白，對手執黑先下。"
                else -> "你執黑，先下第一手。"
            } else when {
                pair -> "黑棋先擺 $stones 子，白棋先下第一手。"
                white -> "對手執黑，先擺 $stones 子；你執白，先下第一手。"
                else -> "你執黑，先擺 $stones 子；白棋先下第一手。"
            }
            val detail = rivals[difficulty.selectedItemPosition].detail
            val archive = if (previous?.moves?.isNotEmpty() == true) "\n原局會保留在這位玩家的棋譜。" else ""
            val quota = when (val remaining = players.remainingGames(LocalDate.now(), profiles[selected].first)) {
                null -> ""
                0 -> "今天的新局額度用完囉。\n"
                else -> "今天還能開 $remaining 盤新局。\n"
            }
            summary.text = "$quota$detail\n$opening$archive"
        }
        player.setSelection(selected)
        defaults(requestedSize)
        val listener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
                if (parent === player && position != selected) {
                    selected = position
                    previous = players.savedGame(profiles[selected].first)
                    defaults()
                }
                describeOpening()
            }
            override fun onNothingSelected(parent: AdapterView<*>) = Unit
        }
        for (spinner in listOf(player, difficulty, handicap, color)) spinner.onItemSelectedListener = listener
        describeOpening()
        val dialog = AlertDialog.Builder(this).setTitle("新局設定")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("開始新局", null).setNegativeButton("取消", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val id = profiles[player.selectedItemPosition].first
            if (players.remainingGames(LocalDate.now(), id) == 0) {
                summary.text = DAILY_LIMIT_MESSAGE
                summary.post { summary.requestRectangleOnScreen(android.graphics.Rect(0, 0, summary.width, summary.height)) }
                return@setOnClickListener
            }
            val rival = rivals[difficulty.selectedItemPosition]
            val next = Match(sizes[size.selectedItemPosition], rival,
                handicap = handicaps[handicap.selectedItemPosition],
                playWhite = rival != Rival.PAIR && color.selectedItemPosition == 1)
            generation++
            players.startGame(id, next)
            match = next
            dialog.dismiss()
            update(saved = true)
        }
    }

    private fun play(point: Int) {
        if (thinking || review != null) return
        val date = LocalDate.now()
        val first = !match.hasHumanTurn && !players.hasStarted(match)
        if (first && players.remainingGames(date) == 0) {
            ui.message(DAILY_LIMIT_MESSAGE, "可以到棋譜看看之前下過的棋。")
            return
        }
        if (!match.play(point)) {
            ui.message("${coordinate(point, game.size)} 不能落子", if (point >= 0 && game.board[point] != 0) "此處已有棋子" else "不能自殺或重複先前的盤面")
            return
        }
        if (first) players.countGame(match, date)
        update(saved = first)
    }

    private fun update(saved: Boolean = false) {
        if (!saved) players.save(match)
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
        if (!match.canUndo) return
        if (players.remainingUndos(match) == 0) {
            ui.message("這盤的悔棋用完啦，下一手再想想看！", "棋局沒有變動。")
            return
        }
        generation++
        if (thinking) gnu.stop()
        match.undo()
        players.countUndo(match)
        update(saved = true)
    }

    private fun draw() {
        val stage = match.stage
        val score = if (stage == Stage.PLAY) null else game.score(match.dead)
        val turns = game.moves.size
        ui.header(game.size, match.rival, review = false)
        val today = LocalDate.now()
        ui.learning(players.name, !thinking)
        ui.challengeQuota(players.remainingChallenges(today))
        val newLabel = players.remainingGames(today)?.let { "新局\n今日剩${it}盤" } ?: "新局"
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
                val hasLesson = game.captures[if (match.playWhite && match.rival != Rival.PAIR) 1 else 2] > 0
                val recount = "重新算地" to { match.count(); update() }
                val replay = "覆盤" to { openReview(record) }
                val start = newLabel to { newGame() }
                if (hasLesson) {
                    ui.actions(recount, replay, "看一手" to { openReview(record, CaptureLesson.from(record)) }, start, primary = 2)
                } else ui.actions(recount, replay, start, primary = 1)
            } else {
                ui.message(totals, "自動估算，叉號為死子。點棋串修正，目前 ${match.dead.size} 顆。")
                ui.actions("續弈" to { match.resume(); update() }, "判勝負" to { match.confirm(); update() }, primary = 1)
            }
            return
        }
        val last = game.moves.lastOrNull()?.let { (if (game.turn == 2) "黑" else "白") + " ${coordinate(it, game.size)}　" }.orEmpty()
        val who = if (game.turn == 1) "輪到黑棋" else "輪到白棋"
        val side = if (match.playWhite) "白" else "黑"
        val player = if (match.rival == Rival.PAIR) "" else "你執$side。"
        val handicap = if (game.handicap > 0) "黑先擺 ${game.handicap} 子，" else ""
        val help = "$player${handicap}白貼 ${game.komi} 目。虛手＝不落子，連續兩次即結算。"
        ui.message(last + if (thinking) "${match.rival.title} 思考中" else who, help)
        val undoLabel = players.remainingUndos(match)?.let { "悔棋\n（剩${it}次）" } ?: "悔棋"
        val undoAction = if (match.canUndo) ::undo else null
        if (match.computerTurn && !thinking) {
            ui.actions(undoLabel to undoAction, "重試" to { update(saved = true) }, newLabel to { newGame() }, primary = 1)
            return
        }
        ui.actions(undoLabel to undoAction,
            "虛手" to if (thinking) null else { -> play(-1) },
            "算地" to if (thinking || 1 !in game.board || 2 !in game.board) null else { -> match.count(); update() },
            newLabel to if (thinking) null else { -> newGame() }, primary = if (!thinking && turns == 0) 3 else -1)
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
            contentDescription = "玩家名稱"
            setSingleLine(true)
            if (!add) setText(players.name)
        }
        val dialog = AlertDialog.Builder(this).setTitle(if (add) "新增玩家" else "修改名字")
            .setView(name).setPositiveButton("儲存", null).setNegativeButton("取消", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = name.text.toString().trim()
            if (text.isEmpty()) {
                name.error = "請輸入名稱"
            } else if (players.names.any { (id, existing) -> (add || id != players.active) && existing == text }) {
                name.error = "這個名字有人用了，換個名字吧。"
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

    private fun library() {
        val all = players.games()
        val format = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.TAIWAN)
        val items = ui.rows(all.size + 1) { i ->
            if (i == 0) "目前棋局　${game.size} 路 · ${game.moves.size} 手"
            else {
                val item = all[i - 1]
                item.summary(format.format(Date(item.started)))
            }
        }
        AlertDialog.Builder(this).setTitle("棋譜 · ${players.name}")
            .setAdapter(items) { _, i -> openReview(if (i == 0) match.record() else all[i - 1].record()) }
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
            val learner = if (record.playWhite && record.rival != Rival.PAIR) "白" else "黑"
            val opponent = if (learner == "白") "黑" else "白"
            ui.message(if (before) "看一手・${learner}棋剩一口氣" else "$opponent $place 吃掉 ${step.stones.size} 顆${learner}棋",
                if (before) "方框 $place 是圈起棋串最後一口氣。" else "落子佔了最後一口氣，所以${learner}棋被提走。")
            ui.actions((if (before) "看吃子" to { seek(1) } else "回到被吃前" to { seek(-1) }),
                "試另一手" to if (step.ply > 0) { -> beginTrial() } else null,
                "完整覆盤" to { lesson = null; seek(0) }, "返回" to ::closeReview)
            return
        }
        ui.board.render(board, null, emptySet(), false)
        val last = board.moves.lastOrNull()?.let { (if (board.turn == 2) "黑" else "白") + " ${coordinate(it, board.size)}" }
        val opening = if (record.handicap == 0) "開局" else "開局 · 讓 ${record.handicap} 子"
        ui.message("覆盤　${last ?: opening}", "可用機身翻頁鍵逐手查看，按右上角返回棋局。")
        val jump: Pair<String, (() -> Unit)?> = if (cursor == 0)
            "末手" to if (record.moves.isEmpty()) null else { -> seek(record.moves.size) }
        else "開局" to { seek(-cursor) }
        ui.actions(jump,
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
        if (trialFeedback != null) return
        if (!board.play(point)) {
            ui.message("這裡不能落子", "請換個空點，試著多留一口氣。")
            return
        }
        val attackingColor = board.turn
        val threatened = step.stones.count { board.board[it] == 3 - attackingColor }
        val originalThreat = board.play(step.point)
        val taken = threatened - step.stones.count { board.board[it] == 3 - attackingColor }
        val opponent = if (attackingColor == 1) "黑" else "白"
        trialFeedback = when {
            !originalThreat -> "這次${opponent}棋不能下原本的吃子點。"
            taken == 0 -> "${opponent}下原本那一點，但這次沒有吃到這串。"
            else -> "${opponent}下原本那一點，仍吃了 $taken 顆。"
        }
        drawTrial()
    }

    private fun drawTrial() {
        val board = requireNotNull(trial)
        val step = requireNotNull(lesson)
        ui.stats(board, null, "${board.moves.size} 手")
        ui.board.render(board, null, emptySet(), trialFeedback == null, step.stones,
            if (trialFeedback == null) -1 else step.point)
        val record = requireNotNull(review)
        val learner = if (record.playWhite && record.rival != Rival.PAIR) "白" else "黑"
        ui.message("試另一手・${learner}先", trialFeedback ?: "試著接出去或多留一口氣；不會改原棋譜。")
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
        if (thinking || match.computerTurn || trial != null) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (study.active) study.step(direction)
            else {
                if (review == null) openReview(match.record())
                seek(direction)
            }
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
        study.save(outState)
        review?.let { record ->
            outState.putString("review", record.encode())
            outState.putInt("cursor", requireNotNull(replay).moves.size)
            outState.putBoolean("lesson", lesson != null)
            trial?.let { board ->
                outState.putBoolean("trial", true)
                board.moves.getOrNull(requireNotNull(lesson).ply - 1)?.let { outState.putInt("tried", it) }
            }
        }
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Android 11 back action")
    override fun onBackPressed() {
        when {
            study.active -> study.close()
            trial != null -> {
                trial = null
                seek(requireNotNull(lesson).ply - requireNotNull(replay).moves.size)
            }
            review != null -> closeReview()
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        generation++
        worker.shutdownNow()
        gnu.stop()
        super.onDestroy()
    }
}
