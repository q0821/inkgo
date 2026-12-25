package io.github.q0821.inkgo

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

class InkLayout(context: Context) : LinearLayout(context) {
    private val compact = resources.configuration.screenWidthDp < 460
    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
    private fun label(sp: Int, bold: Boolean = false) = TextView(context).apply {
        gravity = Gravity.CENTER
        textSize = sp.toFloat()
        setTextColor(Color.BLACK)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        isSingleLine = true
        setAutoSizeTextTypeUniformWithConfiguration(11, sp, 1, TypedValue.COMPLEX_UNIT_SP)
    }
    private fun row(height: Int) = LinearLayout(context).also {
        it.gravity = Gravity.CENTER_VERTICAL
        addView(it, LayoutParams(LayoutParams.MATCH_PARENT, dp(height)))
    }
    private fun LinearLayout.cell(view: View, weight: Float = 1f, inset: Int = 0) {
        addView(view, LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
            setMargins(dp(inset), 0, dp(inset), 0)
        })
    }
    private fun box(fill: Int, border: Int = Color.BLACK) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), border)
    }
    private fun control() = Button(context).apply {
        isAllCaps = false
        setPadding(dp(3), 0, dp(3), 0)
        isSingleLine = true
        setAutoSizeTextTypeUniformWithConfiguration(12, if (compact) 16 else 18, 1, TypedValue.COMPLEX_UNIT_SP)
        stateListAnimator = null
        setTextColor(android.content.res.ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_selected), intArrayOf()),
            intArrayOf(Color.DKGRAY, Color.WHITE, Color.BLACK)
        ))
        background = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), box(Color.WHITE, Color.LTGRAY))
            addState(intArrayOf(android.R.attr.state_selected), box(Color.BLACK))
            addState(intArrayOf(android.R.attr.state_focused), box(Color.LTGRAY))
            addState(intArrayOf(), box(Color.WHITE))
        }
    }

    val sizeMenu = control()
    val rivalMenu = control()
    val library = control().apply { text = "棋譜" }
    val board = BoardView(context)
    private val black = label(16)
    private val count = label(16)
    private val white = label(16)
    private val status = label(20, true)
    private val hint = label(15)
    private val keys = List(4) { control() }

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.WHITE)
        setPadding(dp(6), dp(10), dp(6), dp(6))
        row(50).apply {
            cell(label(if (compact) 22 else 26, true).apply {
                text = "墨棋"
                letterSpacing = 0.1f
                typeface = Typeface.SERIF
                setPadding(0, 0, dp(3), 0)
            }, 0.86f)
            cell(sizeMenu, 1f, 3)
            cell(rivalMenu, 1.32f, 3)
            cell(library, 0.86f, 3)
        }
        row(36).apply {
            cell(black)
            cell(count)
            cell(white)
        }
        addView(board, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        addView(status, LayoutParams(LayoutParams.MATCH_PARENT, dp(41)))
        row(52).apply { keys.forEach { cell(it, 1f, 3) } }
        addView(hint, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)))
    }

    fun stats(game: Game, score: Score?, step: String) {
        black.text = if (score == null) "黑提 ${game.captures[1]}" else "黑地 ${score.territory.count { it == 1 }}"
        white.text = if (score == null) "白提 ${game.captures[2]}" else "白地 ${score.territory.count { it == 2 }}"
        count.text = step
    }

    fun message(title: String, detail: String) {
        status.text = title
        hint.text = detail
    }

    fun actions(vararg items: Pair<String, (() -> Unit)?>, primary: Int = -1) {
        keys.forEachIndexed { index, key ->
            val item = items.getOrNull(index)
            key.visibility = if (item == null) GONE else VISIBLE
            if (item != null) {
                key.text = item.first
                key.isSelected = index == primary
                key.isEnabled = item.second != null
                key.setOnClickListener { item.second?.invoke() }
            }
        }
    }
}
