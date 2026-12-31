package io.github.q0821.inkgo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import kotlin.math.roundToInt

class InkLayout(context: Context) : LinearLayout(context) {
    private val landscape = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
    private val compact = landscape || resources.configuration.screenWidthDp < 500
    private val controls = if (landscape) LinearLayout(context).apply { orientation = VERTICAL } else this
    private val largeText = resources.configuration.fontScale > 1.25f
    private val gutter = if (compact) 5 else 15
    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

    // In the normal reader layout sizes are fixed. Only shrink text where space is tight.
    private fun TextView.fit(sp: Int, flexible: Boolean = false) {
        maxLines = 1
        setHorizontallyScrolling(false)
        textSize = sp.toFloat()
        if (compact || largeText || flexible) {
            setAutoSizeTextTypeUniformWithConfiguration(11, sp, 1, TypedValue.COMPLEX_UNIT_SP)
        }
    }

    private fun label(sp: Int, bold: Boolean = false, flexible: Boolean = false) = TextView(context).apply {
        gravity = Gravity.CENTER
        fit(sp, flexible)
        setTextColor(Color.BLACK)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun TextView.showText(value: String) {
        if (text != value) text = value
    }

    private fun row(height: Int, inset: Int = gutter) = LinearLayout(context).also {
        it.gravity = Gravity.CENTER_VERTICAL
        it.setPadding(dp(inset), 0, dp(inset), 0)
        controls.addView(it, LayoutParams(LayoutParams.MATCH_PARENT, dp(height)))
    }

    private fun LinearLayout.cell(view: View, weight: Float = 1f, inset: Int = 0) {
        addView(view, LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
            setMargins(dp(inset), 0, dp(inset), 0)
        })
    }

    private fun box(fill: Int, border: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), border)
        cornerRadius = dp(5).toFloat()
    }

    private val keyColors = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_selected), intArrayOf()),
        intArrayOf(Color.DKGRAY, Color.WHITE, Color.BLACK)
    )

    // Draw beside the actual text instead of reserving an extra ImageView per key.
    private inner class Key(outlined: Boolean) : Button(this@InkLayout.context) {
        private var icon: Drawable? = null
        private var iconId = 0
        private var after = false
        private val gap = dp(8)
        var action: (() -> Unit)? = null

        init {
            isAllCaps = false
            fit(if (compact) 16 else 18, flexible = outlined)
            if (outlined) maxLines = 2
            setPadding(dp(3), 0, dp(3), 0)
            stateListAnimator = null
            setTextColor(keyColors)
            background = StateListDrawable().apply {
                if (outlined) addState(intArrayOf(-android.R.attr.state_enabled), box(Color.WHITE, Color.LTGRAY))
                addState(intArrayOf(android.R.attr.state_selected, android.R.attr.state_focused),
                    box(Color.BLACK, Color.WHITE).apply { setStroke(dp(3), Color.GRAY) })
                addState(intArrayOf(android.R.attr.state_selected), box(Color.BLACK, Color.BLACK))
                addState(intArrayOf(android.R.attr.state_pressed), box(Color.LTGRAY, Color.BLACK))
                addState(intArrayOf(android.R.attr.state_focused), box(Color.WHITE, Color.BLACK).apply { setStroke(dp(3), Color.BLACK) })
                if (outlined) addState(intArrayOf(), box(Color.WHITE, Color.BLACK))
            }
            if (outlined) setOnClickListener { action?.invoke() }
        }

        fun symbol(id: Int, trailing: Boolean = false) {
            if (compact || largeText || id == iconId) return
            iconId = id
            after = trailing
            icon = if (id == 0) null else context.getDrawable(id)?.mutate()
            val space = icon?.let { it.intrinsicWidth + gap } ?: 0
            setPadding(dp(3) + if (after) 0 else space, 0, dp(3) + if (after) space else 0, 0)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val image = icon ?: return
            val textWidth = layout.getLineWidth(0).roundToInt()
            val start = (width - textWidth - gap - image.intrinsicWidth) / 2
            val x = scrollX + if (after) start + textWidth + gap else start
            val y = scrollY + (height - image.intrinsicHeight) / 2
            image.setBounds(x, y, x + image.intrinsicWidth, y + image.intrinsicHeight)
            image.alpha = if (isEnabled) 255 else 150
            image.draw(canvas)
        }
    }

    private fun player(black: Boolean) = label(17).apply {
        val stone = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(17), dp(17))
            setColor(if (black) Color.BLACK else Color.WHITE)
            setStroke(dp(2), Color.BLACK)
        }
        gravity = Gravity.CENTER_VERTICAL or if (black) Gravity.START else Gravity.END
        compoundDrawablePadding = dp(if (compact) 5 else 9)
        if (black) setCompoundDrawablesWithIntrinsicBounds(stone, null, null, null)
        else setCompoundDrawablesWithIntrinsicBounds(null, null, stone, null)
    }

    private val sizeKey = Key(false).apply { symbol(R.drawable.pick, true) }
    private val rivalKey = Key(false).apply { symbol(R.drawable.pick, true) }
    private val recordKey = Key(false).apply { text = "棋譜"; symbol(R.drawable.records) }
    val sizeMenu: Button get() = sizeKey
    val rivalMenu: Button get() = rivalKey
    val library: Button get() = recordKey
    val board = BoardView(context)
    private val black = player(true)
    private val count = label(16)
    private val white = player(false)
    private val status = label(20, true, flexible = true)
    private val hint = label(15, flexible = true).apply {
        maxLines = 2
        setPadding(dp(8), 0, dp(8), 0)
    }
    private val keys = List(4) { Key(true) }
    val players: Button = Key(false).apply {
        symbol(R.drawable.pick, true)
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    val daily: Button = Key(false).apply {
        fit(if (compact) 16 else 18, flexible = true)
        symbol(R.drawable.pick, true)
    }
    private val prompt = label(20, true, flexible = true).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val learningRow: LinearLayout
    private val statsRow: LinearLayout
    private val studyInfo = label(16, flexible = true).apply {
        visibility = GONE
        ellipsize = android.text.TextUtils.TruncateAt.END
    }
    val brand = label(if (compact) 21 else 28, true)

    init {
        orientation = if (landscape) HORIZONTAL else VERTICAL
        setBackgroundColor(Color.WHITE)
        setPadding(dp(6), dp(6), dp(6), dp(5))
        if (landscape) {
            addView(board, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            val panel = ScrollView(context).apply { addView(controls) }
            val panelWidth = (resources.configuration.screenWidthDp * 0.46f).roundToInt().coerceIn(276, 440)
            addView(panel, LayoutParams(dp(panelWidth), LayoutParams.MATCH_PARENT))
        }
        row(53).apply {
            cell(brand.apply {
                text = "墨棋"
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                letterSpacing = 0.09f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                if (!compact && !largeText) {
                    compoundDrawablePadding = dp(11)
                    setCompoundDrawablesWithIntrinsicBounds(R.drawable.ink_seal, 0, 0, 0)
                }
            }, if (compact) 0.85f else 1.65f)
            cell(sizeKey, 1f, 4)
            cell(rivalKey, 1.22f, 4)
            cell(recordKey, 1f, 4)
        }
        controls.addView(View(context).apply { setBackgroundColor(Color.BLACK) }, LayoutParams(LayoutParams.MATCH_PARENT, dp(1)).apply {
            setMargins(dp(gutter), 0, dp(gutter), 0)
        })
        learningRow = row(48).apply {
            cell(players)
            cell(daily)
            cell(prompt, 2f)
        }
        statsRow = row(36).apply {
            cell(black)
            cell(count)
            cell(white)
        }
        controls.addView(studyInfo, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))
        if (!landscape) addView(board, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        controls.addView(status, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))
        row(52, gutter - 4).apply { keys.forEach { cell(it, 1f, 4) } }
        controls.addView(hint, LayoutParams(LayoutParams.MATCH_PARENT, dp(if (largeText) 62 else 46)))
    }

    // Let the dialog recycle variable-height rows instead of clipping two lines to 48 dp.
    internal fun rows(size: Int, label: (Int) -> String) = object : BaseAdapter() {
        override fun getCount() = size
        override fun getItem(position: Int) = label(position)
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? TextView ?: TextView(parent.context).apply {
                setTextColor(Color.BLACK)
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(48)
                setPadding(dp(24), dp(10), dp(24), dp(10))
                setLineSpacing(dp(3).toFloat(), 1f)
            }
            row.showText(getItem(position))
            return row
        }
    }

    private var displayedSize = 0
    private var displayedRival: Rival? = null
    private var reviewing = false

    fun header(size: Int, rival: Rival, review: Boolean) {
        statsRow.visibility = VISIBLE
        studyInfo.visibility = GONE
        if (displayedSize != size || reviewing != review) {
            sizeKey.showText("$size 路")
            sizeKey.contentDescription = if (review) "覆盤棋盤，$size 路" else "棋盤，$size 路"
            displayedSize = size
        }
        if (displayedRival != rival || reviewing != review) {
            rivalKey.showText(rival.title)
            rivalKey.contentDescription = if (review) "覆盤對手，${rival.title}" else "對手與難度，${rival.title}"
            displayedRival = rival
        }
        if (reviewing != review) {
            reviewing = review
            recordKey.text = if (review) "返回" else "棋譜"
            recordKey.symbol(if (review) 0 else R.drawable.records)
            sizeKey.symbol(if (review) 0 else R.drawable.pick, true)
            rivalKey.symbol(if (review) 0 else R.drawable.pick, true)
        }
    }

    internal fun study(level: String, number: Int, title: String, source: String, name: String, progress: String) {
        if (!reviewing || displayedSize != 0) {
            reviewing = true
            displayedSize = 0
            displayedRival = null
            sizeKey.symbol(0)
            rivalKey.symbol(0)
            sizeKey.isEnabled = false
            rivalKey.isEnabled = false
            sizeKey.contentDescription = null
            rivalKey.contentDescription = null
            recordKey.isEnabled = true
            recordKey.text = "返回"
            recordKey.symbol(0)
            statsRow.visibility = GONE
            studyInfo.visibility = VISIBLE
        }
        sizeKey.showText(level)
        rivalKey.showText("第 $number 題")
        studyInfo.showText("$source　$progress")
        learning(name, false, title)
    }

    fun learning(name: String, enabled: Boolean, question: String? = null, visible: Boolean = true) {
        if (players.text != name) {
            players.showText(name)
            players.contentDescription = "切換本機玩家：$name"
        }
        players.isEnabled = enabled
        daily.isEnabled = enabled
        learningRow.visibility = if (visible) VISIBLE else GONE
        players.visibility = if (question == null) VISIBLE else GONE
        daily.visibility = players.visibility
        prompt.visibility = if (question == null) GONE else VISIBLE
        prompt.showText(question.orEmpty())
    }

    internal fun challengeQuota(remaining: Int?) {
        daily.showText(if (remaining == null) "每日死活" else "每日死活（剩${remaining}題）")
    }

    fun stats(game: Game, score: Score?, step: String) {
        black.showText(if (score == null) "黑提 ${game.captures[1]}" else "黑地 ${score.territory.count { it == 1 }}")
        white.showText(if (score == null) "白提 ${game.captures[2]}" else "白地 ${score.territory.count { it == 2 }}")
        count.showText(step)
    }

    fun message(title: String, detail: String) {
        status.showText(title)
        hint.showText(detail)
    }

    fun actions(vararg items: Pair<String, (() -> Unit)?>, primary: Int = -1) {
        keys.forEachIndexed { index, key ->
            val item = items.getOrNull(index)
            key.visibility = if (item == null) GONE else VISIBLE
            key.action = item?.second
            if (item != null) {
                if (key.text != item.first || key.isSelected != (index == primary)) {
                    key.showText(item.first)
                    key.symbol(when (item.first) {
                        "悔棋" -> R.drawable.undo
                        "虛手" -> R.drawable.pass
                        "算地" -> R.drawable.score
                        "新局" -> if (index == primary) 0 else R.drawable.new_match
                        else -> 0
                    })
                }
                key.isSelected = index == primary && item.second != null
                key.isEnabled = item.second != null
            }
        }
    }
}
