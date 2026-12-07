package com.memerec.app.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.memerec.app.R

/**
 * Draws the keys and turns touches into key presses.
 *
 * A key is typed when its finger lifts, or as soon as another finger comes down, so fast two-thumb
 * typing keeps its order. Holding a key types its [Key.alt]; holding backspace repeats.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val dark: Boolean) : View(context) {

    /** Called for every key press. `text` is what to type for [KeyKind.TEXT] keys. */
    var onKey: (key: Key, text: String) -> Unit = { _, _ -> }

    var rows: KeyRows = emptyList()
        set(value) {
            field = value
            // Fingers still down belong to the old keys. This can run inside a key press, so mark, don't remove.
            stopHold()
            touches.values.forEach { it.done = true }
            layoutKeys()
            invalidate()
        }

    /** Draws the shift key as active. */
    var shiftOn = false
        set(value) {
            field = value
            invalidate()
        }

    private class Placed(val key: Key, val rect: RectF)
    private class Touch(val placed: Placed, var done: Boolean = false)

    private var placed: List<List<Placed>> = emptyList()
    private val touches = HashMap<Int, Touch>()
    private var holdAction: Runnable? = null

    private val gap = dp(2.5f)
    private val radius = dp(6f)
    private val keyColor = if (dark) Color.rgb(60, 64, 67) else Color.WHITE
    private val actionColor = if (dark) Color.rgb(44, 46, 50) else Color.rgb(204, 208, 214)
    private val pressedColor = if (dark) Color.rgb(95, 99, 104) else Color.rgb(176, 182, 190)
    private val textColor = if (dark) Color.rgb(232, 234, 237) else Color.rgb(32, 33, 36)
    private val accentColor = if (dark) Color.rgb(138, 180, 248) else Color.rgb(26, 86, 219)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val icons: Map<KeyKind, Drawable> = mapOf(
        KeyKind.SHIFT to R.drawable.ic_key_shift,
        KeyKind.BACKSPACE to R.drawable.ic_key_backspace,
        KeyKind.ENTER to R.drawable.ic_key_enter,
    ).mapValues { context.getDrawable(it.value)!!.mutate() }

    private fun dp(value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    // ---- layout ----

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutKeys()

    private fun layoutKeys() {
        if (width == 0 || height == 0 || rows.isEmpty()) {
            placed = emptyList()
            return
        }
        val widest = rows.maxOf { row -> row.sumOf { it.width.toDouble() } }.toFloat()
        val unit = width / widest
        val rowHeight = height.toFloat() / rows.size
        placed = rows.mapIndexed { r, row ->
            // Shorter rows are centred, like the ㅁㄴㅇㄹ row.
            var x = (width - unit * row.sumOf { it.width.toDouble() }.toFloat()) / 2f
            row.map { key ->
                val rect = RectF(x, r * rowHeight, x + unit * key.width, (r + 1) * rowHeight)
                x = rect.right
                Placed(key, rect)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val pressed = touches.values.filter { !it.done }.map { it.placed }
        for (row in placed) for (p in row) {
            val key = p.key
            fill.color = when {
                p in pressed -> pressedColor
                key.kind == KeyKind.SHIFT && shiftOn -> accentColor
                key.kind == KeyKind.TEXT || key.kind == KeyKind.SPACE -> keyColor
                else -> actionColor
            }
            val r = p.rect
            canvas.drawRoundRect(r.left + gap, r.top + gap, r.right - gap, r.bottom - gap, radius, radius, fill)
            val color = if (key.kind == KeyKind.SHIFT && shiftOn) keyColor else textColor
            val icon = icons[key.kind]
            if (icon != null) {
                val half = dp(12f).toInt()
                icon.setBounds(r.centerX().toInt() - half, r.centerY().toInt() - half, r.centerX().toInt() + half, r.centerY().toInt() + half)
                icon.setTint(color)
                icon.draw(canvas)
                continue
            }
            label.color = color
            label.textSize = dp(if (key.kind == KeyKind.TEXT && key.label.length == 1) 20f else 15f)
            canvas.drawText(key.label, r.centerX(), r.centerY() - (label.ascent() + label.descent()) / 2f, label)
        }
    }

    // ---- touch ----

    private fun keyAt(x: Float, y: Float): Placed? {
        if (placed.isEmpty()) return null
        val row = placed[(y / (height.toFloat() / placed.size)).toInt().coerceIn(0, placed.size - 1)]
        // A touch in the side margin of a short row belongs to the nearest key.
        return row.firstOrNull { x < it.rect.right } ?: row.lastOrNull()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // Type whatever the other fingers are still holding first, to keep the order.
                touches.values.forEach { finish(it) }
                val index = event.actionIndex
                val hit = keyAt(event.getX(index), event.getY(index)) ?: return true
                val touch = Touch(hit)
                touches[event.getPointerId(index)] = touch
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                startHold(touch)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                touches.remove(event.getPointerId(event.actionIndex))?.let { finish(it) }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        invalidate()
        return true
    }

    private fun startHold(touch: Touch) {
        stopHold()
        val key = touch.placed.key
        val action: Runnable = when {
            key.kind == KeyKind.BACKSPACE -> {
                // Backspace deletes at once and keeps deleting while held.
                touch.done = true
                onKey(key, "")
                object : Runnable {
                    override fun run() {
                        onKey(key, "")
                        // The key press may have ended the hold (for example by changing the keys).
                        if (holdAction === this) postDelayed(this, REPEAT_MS)
                    }
                }
            }
            key.alt != null -> Runnable {
                touch.done = true
                onKey(key, key.alt)
                invalidate()
            }
            else -> return
        }
        holdAction = action
        postDelayed(action, HOLD_MS)
    }

    private fun stopHold() {
        holdAction?.let { removeCallbacks(it) }
        holdAction = null
    }

    private fun finish(touch: Touch) {
        stopHold()
        if (touch.done) return
        touch.done = true
        onKey(touch.placed.key, touch.placed.key.label)
    }

    private fun cancelTouches() {
        stopHold()
        touches.clear()
    }

    override fun onDetachedFromWindow() {
        cancelTouches()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val HOLD_MS = 350L
        const val REPEAT_MS = 50L
    }
}
