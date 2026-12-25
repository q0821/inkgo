package io.github.q0821.inkgo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import kotlin.math.min
import kotlin.math.roundToInt

class BoardView(context: Context) : View(context) {
    var onPoint: (Int) -> Unit = {}

    private val density = resources.displayMetrics.density
    private val line = (0.8f * density).roundToInt().coerceAtLeast(1).toFloat()
    private val grid = Paint().apply { color = Color.BLACK; strokeWidth = line }
    private val edge = Paint(grid).apply { strokeWidth = line + 1f }
    private val border = FloatArray(16)
    private var lines = FloatArray(0)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var leftEdge = 0f
    private var topEdge = 0f
    private var step = 0f
    private var size = 0

    // Game mutates in place. Keep just the visible state, reusing storage across moves.
    private var stones = IntArray(0)
    private var territory = IntArray(0)
    private var dead = BooleanArray(0)
    private var last = NO_ID
    private var scoring = false
    private var interactive = false
    private var cursor = 0
    private var pressedPoint = NO_ID
    private var confirmKey = KeyEvent.KEYCODE_UNKNOWN

    init {
        isFocusable = true
        setDefaultFocusHighlightEnabled(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun render(game: Game, score: Score?, dead: Set<Int>, interactive: Boolean) {
        val resized = size != game.size
        if (resized) {
            clearVirtualFocus()
            hoveredPoint = NO_ID
            size = game.size
            lines = FloatArray((size - 2) * 8)
            stones = IntArray(game.board.size)
            territory = IntArray(stones.size)
            this.dead = BooleanArray(stones.size)
            cursor = stones.size / 2
            placeGrid()
        }
        val latest = game.moves.lastOrNull() ?: NO_ID
        var changed = resized || last != latest
        last = latest
        for (p in stones.indices) {
            val stone = game.board[p]
            val owner = score?.territory?.get(p) ?: 0
            val marked = stone != 0 && dead.isNotEmpty() && p in dead
            if (stones[p] != stone || territory[p] != owner || this.dead[p] != marked) {
                stones[p] = stone
                territory[p] = owner
                this.dead[p] = marked
                changed = true
            }
        }
        if (!changed && this.interactive == interactive && scoring == (score != null)) return
        this.interactive = interactive
        if (scoring != (score != null)) changed = true
        scoring = score != null
        pressedPoint = NO_ID
        confirmKey = KeyEvent.KEYCODE_UNKNOWN
        if (changed) invalidate()
        if (accessibility.isEnabled) sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val horizontal = paddingLeft + paddingRight
        val vertical = paddingTop + paddingBottom
        fun available(spec: Int, padding: Int) = if (MeasureSpec.getMode(spec) == MeasureSpec.UNSPECIFIED) {
            Int.MAX_VALUE
        } else MeasureSpec.getSize(spec) - padding
        val limit = min(available(widthMeasureSpec, horizontal), available(heightMeasureSpec, vertical))
        val side = if (limit == Int.MAX_VALUE) resources.displayMetrics.widthPixels else limit.coerceAtLeast(0)
        setMeasuredDimension(resolveSize(side + horizontal, widthMeasureSpec), resolveSize(side + vertical, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (changed) placeGrid()
    }

    private fun placeGrid() {
        val w = width - paddingLeft - paddingRight
        val h = height - paddingTop - paddingBottom
        val side = min(w, h).coerceAtLeast(0)
        leftEdge = paddingLeft + (w - side) / 2f
        topEdge = paddingTop + (h - side) / 2f
        if (size == 0) return
        step = side.toFloat() / size
        val end = size - 1
        val half = edge.strokeWidth / 2
        for (i in 0..end) {
            val coords = if (i == 0 || i == end) border else lines
            val offset = when (i) {
                0 -> 0
                end -> 8
                else -> (i - 1) * 8
            }
            coords[offset] = x(i)
            coords[offset + 1] = y(0) - half
            coords[offset + 2] = x(i)
            coords[offset + 3] = y(end) + half
            coords[offset + 4] = x(0) - half
            coords[offset + 5] = y(i)
            coords[offset + 6] = x(end) + half
            coords[offset + 7] = y(i)
        }
    }

    private fun x(column: Int) = leftEdge + (column + 0.5f) * step
    private fun y(row: Int) = topEdge + (row + 0.5f) * step

    private fun pointAt(px: Float, py: Float): Int {
        if (step <= 0f || px < leftEdge || py < topEdge) return NO_ID
        val column = ((px - leftEdge) / step).toInt()
        val row = ((py - topEdge) / step).toInt()
        return if (column < size && row < size) row * size + column else NO_ID
    }

    override fun onDraw(canvas: Canvas) {
        if (step <= 0f) return
        canvas.drawLines(lines, grid)
        canvas.drawLines(border, edge)
        val radius = step * 0.458f
        val outline = (step * 0.05f).coerceIn(1f, 2.5f * density)
        for (p in stones.indices) {
            val column = p % size
            val row = p / size
            val cx = x(column)
            val cy = y(row)
            val stone = stones[p]
            if (stone != 0) {
                ink.color = Color.BLACK
                canvas.drawCircle(cx, cy, radius, ink)
                if (stone == 2) {
                    ink.color = Color.WHITE
                    canvas.drawCircle(cx, cy, (radius - outline).coerceAtLeast(0f), ink)
                }
                val opposite = if (stone == 1) Color.WHITE else Color.BLACK
                if (dead[p]) {
                    val d = step * 0.2f
                    stroke.color = opposite
                    stroke.strokeWidth = step * 0.075f
                    canvas.drawLine(cx - d, cy - d, cx + d, cy + d, stroke)
                    canvas.drawLine(cx - d, cy + d, cx + d, cy - d, stroke)
                } else if (!scoring && p == last) {
                    ink.color = opposite
                    canvas.drawCircle(cx, cy, step * 0.105f, ink)
                }
            } else if (territory[p] != 0) {
                val d = step * 0.15f
                ink.color = Color.WHITE
                canvas.drawRect(cx - d - line, cy - d - line, cx + d + line, cy + d + line, ink)
                ink.color = Color.BLACK
                canvas.drawRect(cx - d, cy - d, cx + d, cy + d, ink)
                if (territory[p] == 2) {
                    val inside = d * 0.65f
                    ink.color = Color.WHITE
                    canvas.drawRect(cx - inside, cy - inside, cx + inside, cy + inside, ink)
                }
            } else if (isStar(column, row)) {
                ink.color = Color.BLACK
                canvas.drawCircle(cx, cy, step * 0.083f, ink)
            }
        }
        if (isFocused) {
            val cx = x(cursor % size)
            val cy = y(cursor / size)
            stroke.color = Color.BLACK
            stroke.strokeWidth = outline
            val d = (step - outline) / 2f
            canvas.drawRect(cx - d, cy - d, cx + d, cy + d, stroke)
        }
    }

    private fun isStar(column: Int, row: Int): Boolean {
        val middle = size / 2
        val near = if (size >= 13) 3 else 2
        val far = size - 1 - near
        val sideX = column == near || column == far
        val sideY = row == near || row == far
        return (column == middle && row == middle) || (sideX && sideY) ||
            (size >= 15 && ((sideX && row == middle) || (sideY && column == middle)))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedPoint = pointAt(event.x, event.y)
                return pressedPoint != NO_ID
            }
            MotionEvent.ACTION_MOVE -> if (pointAt(event.x, event.y) != pressedPoint) pressedPoint = NO_ID
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> pressedPoint = NO_ID
            MotionEvent.ACTION_UP -> {
                val p = pressedPoint
                pressedPoint = NO_ID
                if (p != NO_ID && p == pointAt(event.x, event.y)) {
                    select(p)
                    performClick()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        if (!interactive) return false
        super.performClick()
        onPoint(cursor)
        return true
    }

    private fun select(p: Int) {
        if (cursor == p) return
        cursor = p
        if (isFocused) {
            invalidate()
            virtualEvent(p, AccessibilityEvent.TYPE_VIEW_FOCUSED)
        }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        confirmKey = KeyEvent.KEYCODE_UNKNOWN
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (size > 0) {
            val next = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (cursor % size > 0) cursor - 1 else NO_ID
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (cursor % size < size - 1) cursor + 1 else NO_ID
                KeyEvent.KEYCODE_DPAD_UP -> cursor - size
                KeyEvent.KEYCODE_DPAD_DOWN -> cursor + size
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE -> {
                    if (interactive && event.repeatCount == 0) confirmKey = keyCode
                    return true
                }
                else -> NO_ID
            }
            if (next in stones.indices) {
                select(next)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (confirmKey != KeyEvent.KEYCODE_UNKNOWN && keyCode == confirmKey) {
            confirmKey = KeyEvent.KEYCODE_UNKNOWN
            if (!event.isCanceled) performClick()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    // Expose real intersection bounds to TalkBack without creating a View per point.
    private val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    private var focusedPoint = NO_ID
    private var hoveredPoint = NO_ID

    private fun describe(p: Int) = buildString {
        append("第 ${p / size + 1} 橫線，第 ${p % size + 1} 直線，")
        append(when (stones[p]) { 1 -> "黑子"; 2 -> "白子"; else -> "空點" })
        if (p == last) append("，最後一手")
        if (dead[p]) append("，死子")
        if (territory[p] == 1) append("，黑地")
        if (territory[p] == 2) append("，白地")
    }

    private fun virtualEvent(p: Int, type: Int) {
        if (p == NO_ID || !accessibility.isEnabled) return
        val host = parent ?: return
        val event = AccessibilityEvent.obtain(type)
        event.setSource(this, p)
        event.packageName = context.packageName
        event.className = "android.view.View"
        event.contentDescription = describe(p)
        host.requestSendAccessibilityEvent(this, event)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (!accessibility.isTouchExplorationEnabled) return super.dispatchHoverEvent(event)
        val point = if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) NO_ID else pointAt(event.x, event.y)
        val old = hoveredPoint
        if (point != old) {
            hoveredPoint = point
            virtualEvent(point, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
            virtualEvent(old, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
        }
        return point != NO_ID || old != NO_ID
    }

    private fun clearVirtualFocus() {
        val old = focusedPoint
        focusedPoint = NO_ID
        virtualEvent(old, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
    }

    private fun actionable(p: Int) = interactive && if (scoring) stones[p] != 0 else stones[p] == 0

    private val nodes = object : AccessibilityNodeProvider() {
        private val location = IntArray(2)

        override fun createAccessibilityNodeInfo(p: Int): AccessibilityNodeInfo? {
            val board = this@BoardView
            if (p == HOST_VIEW_ID) {
                val host = AccessibilityNodeInfo.obtain(board)
                board.onInitializeAccessibilityNodeInfo(host)
                host.className = "android.widget.GridView"
                host.collectionInfo = AccessibilityNodeInfo.CollectionInfo.obtain(size, size, false)
                for (point in stones.indices) host.addChild(board, point)
                return host
            }
            if (p !in stones.indices) return null
            val row = p / size
            val column = p % size
            val bounds = Rect(
                (leftEdge + column * step).roundToInt(), (topEdge + row * step).roundToInt(),
                (leftEdge + (column + 1) * step).roundToInt(), (topEdge + (row + 1) * step).roundToInt()
            )
            val node = AccessibilityNodeInfo.obtain(board, p)
            node.setParent(board)
            node.setBoundsInParent(bounds)
            getLocationOnScreen(location)
            bounds.offset(location[0], location[1])
            node.setBoundsInScreen(bounds)
            node.isVisibleToUser = isShown && step > 0f
            node.packageName = context.packageName
            node.className = "android.view.View"
            node.contentDescription = describe(p)
            node.collectionItemInfo = AccessibilityNodeInfo.CollectionItemInfo.obtain(row, 1, column, 1, false)
            node.isEnabled = true
            node.isClickable = actionable(p)
            if (node.isClickable) node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            node.isFocusable = true
            node.isFocused = board.isFocused && cursor == p
            node.addAction(if (node.isFocused) AccessibilityNodeInfo.ACTION_CLEAR_FOCUS else AccessibilityNodeInfo.ACTION_FOCUS)
            node.isAccessibilityFocused = focusedPoint == p
            node.addAction(if (focusedPoint == p) AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS else AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
            return node
        }

        override fun findFocus(focus: Int): AccessibilityNodeInfo? {
            val p = if (focus == AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) focusedPoint else if (isFocused) cursor else NO_ID
            return if (p in stones.indices) createAccessibilityNodeInfo(p) else null
        }

        override fun performAction(p: Int, action: Int, arguments: Bundle?): Boolean {
            if (p == HOST_VIEW_ID) return performAccessibilityAction(action, arguments)
            if (p !in stones.indices) return false
            when (action) {
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    if (p == focusedPoint) return false
                    clearVirtualFocus()
                    focusedPoint = p
                    virtualEvent(p, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                }
                AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    if (p != focusedPoint) return false
                    clearVirtualFocus()
                }
                AccessibilityNodeInfo.ACTION_FOCUS -> {
                    if (!isFocused && !requestFocus()) return false
                    select(p)
                }
                AccessibilityNodeInfo.ACTION_CLEAR_FOCUS -> {
                    if (!isFocused || cursor != p) return false
                    clearFocus()
                }
                AccessibilityNodeInfo.ACTION_CLICK -> {
                    if (!actionable(p)) return false
                    select(p)
                    return performClick()
                }
                else -> return false
            }
            return true
        }
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = nodes
}
