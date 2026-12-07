package com.memerec.app.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.util.TypedValue
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.MotionEvent
import android.view.View
import com.memerec.app.R
import com.memerec.typing.TypingRules
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Draws the keys and turns touches into key presses.
 *
 * A key is typed when its finger lifts, or as soon as another finger comes down, so fast two-thumb
 * typing keeps its order. Holding a key types its long-press choice, or opens a pop-up when there are
 * several; holding backspace repeats. Shift acts when it is pressed and works as a modifier while held.
 *
 * Gestures: holding the space bar, or rubbing across the keys, moves the cursor as the finger moves, and
 * two fingers swiped sideways undo or redo. While a gesture runs no key is typed.
 *
 * The enlarged letter over a pressed key and the pop-up are drawn by [drawFloating] on a [KeyOverlay],
 * because they reach above this view.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, colors: KeyboardColors, private val fontScale: Float = 1f) : View(context) {

    /** Called for every key press. `text` is what to type for [KeyKind.TEXT] keys. */
    var onKey: (key: Key, text: String) -> Unit = { _, _ -> }

    /** Called when shift is released after other keys were pressed while it was held. */
    var onShiftUsed: () -> Unit = {}

    /** Called as the finger moves in a cursor gesture: one step left/right ([dx]) or up/down ([dy]). */
    var onCursor: (dx: Int, dy: Int, select: Boolean) -> Unit = { _, _, _ -> }
    var onUndo: () -> Unit = {}
    var onRedo: () -> Unit = {}
    var onLanguageSwipe: () -> Unit = {}
    var onVoice: () -> Unit = {}

    /** The view that draws what floats above the keys. */
    var overlay: View? = null

    var rows: KeyRows = emptyList()
        set(value) {
            field = value
            // Fingers still down belong to the old keys. This can run inside a key press, so mark, don't remove.
            stopHold()
            touches.values.forEach { it.done = true }
            popup = null
            layoutKeys()
            redraw()
        }

    /** Draws the shift key as active. */
    var shiftOn = false
        set(value) {
            field = value
            invalidate()
        }

    /** Icon of the enter key, which follows the action of the field. */
    var enterIcon = R.drawable.ic_key_enter
        set(value) {
            if (field == value) return
            field = value
            enterDrawable = context.getDrawable(value)!!.mutate()
            invalidate()
        }

    var holdMs = 300L
    var backspaceSpeed = TypingRules.SPEED_NORMAL
    var vibrate = true
    /** 0 weak, 1 normal, 2 strong. */
    var vibrateStrength = 1
    var sound = true
    /** Shows the pressed letter enlarged above its key. */
    var preview = true
    /** Draws each key's long-press character in its corner. */
    var altHints = false
        set(value) {
            field = value
            invalidate()
        }

    /** What holding the space bar does: one of the SPACE_HOLD values. */
    var spaceHold = SPACE_HOLD_CURSOR
    /** Rubbing across the keys moves the cursor, and two fingers swiped sideways undo and redo. */
    var gestures = false
    /** Swiping the space bar sideways changes the language. */
    var spaceSwipesLanguage = false

    /** Lifting the finger away from a consonant key adds the vowel of that direction (모아키). */
    var swipeVowels = false

    /** A pop-up with several rows stays open after the finger lifts, until a choice or another key is pressed. */
    var popupStays = false
    /** False for a keyboard that is only shown, as in the settings. */
    var interactive = true

    /** True while a finger rests on shift. */
    val shiftHeld get() = shiftPointer != NO_POINTER

    private class Placed(val key: Key, val rect: RectF)
    private class Touch(val placed: Placed, val order: Int, val startX: Float, val startY: Float) {
        var done = false
        var x = startX
        var y = startY
        /** Where the cursor gesture last moved the cursor. */
        var stepX = startX
        var stepY = startY
    }
    private class Cell(val text: String, val rect: RectF)
    private class Popup(var pointer: Int, val touch: Touch, val cells: List<Cell>, var selected: Int)

    private var placed: List<List<Placed>> = emptyList()
    private val touches = HashMap<Int, Touch>()
    private var holdAction: Runnable? = null
    private var holdPointer = NO_POINTER
    private var popup: Popup? = null
    private var shiftPointer = NO_POINTER
    private var shiftUsed = false
    private var order = 0
    /** The finger that is moving the cursor, if any. */
    private var cursorPointer = NO_POINTER

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val vibrator = context.getSystemService(Vibrator::class.java)

    private val gap = dp(2.5f)
    private val radius = dp(6f)
    private val keyColor = colors.key
    private val actionColor = colors.action
    private val pressedColor = colors.pressed
    private val textColor = colors.text
    private val hintColor = colors.hint
    private val accentColor = colors.accent
    private val onAccentColor = colors.onAccent
    private val floatColor = colors.float

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.5f)
        strokeCap = Paint.Cap.ROUND
    }
    private val icons: Map<KeyKind, Drawable> = mapOf(
        KeyKind.SHIFT to R.drawable.ic_key_shift,
        KeyKind.BACKSPACE to R.drawable.ic_key_backspace,
    ).mapValues { context.getDrawable(it.value)!!.mutate() }
    private var enterDrawable: Drawable = context.getDrawable(R.drawable.ic_key_enter)!!.mutate()

    private fun dp(value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

    private fun redraw() {
        invalidate()
        overlay?.invalidate()
    }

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
            if (key.kind == KeyKind.GAP) continue
            fill.color = when {
                p in pressed || p === popup?.touch?.placed -> pressedColor
                key.kind == KeyKind.SHIFT && shiftOn -> accentColor
                key.kind == KeyKind.TEXT || key.kind == KeyKind.SPACE -> keyColor
                else -> actionColor
            }
            val r = p.rect
            canvas.drawRoundRect(r.left + gap, r.top + gap, r.right - gap, r.bottom - gap, radius, radius, fill)
            val color = if (key.kind == KeyKind.SHIFT && shiftOn) onAccentColor else textColor
            val icon = if (key.kind == KeyKind.ENTER) enterDrawable else icons[key.kind]
            if (icon != null) {
                val half = dp(12f).toInt()
                icon.setBounds(r.centerX().toInt() - half, r.centerY().toInt() - half, r.centerX().toInt() + half, r.centerY().toInt() + half)
                icon.setTint(color)
                icon.draw(canvas)
                continue
            }
            if (key.kind == KeyKind.SPACE) {
                drawSpaceMark(canvas, r)
                continue
            }
            // The letters are hidden while the keys act as a touch pad.
            if (cursorPointer != NO_POINTER && key.kind == KeyKind.TEXT) continue
            label.color = color
            // Keys that hold several letters are written smaller, words (획추가) smaller still.
            val size = if (key.kind != KeyKind.TEXT || key.label.length > 4) 14f else if (key.label.length > 2) 17f else 20f
            label.textSize = dp(size) * fontScale
            canvas.drawText(key.label, r.centerX(), r.centerY() - (label.ascent() + label.descent()) / 2f, label)
            val hint = key.alt
            if (altHints && hint != null && hint.length == 1) {
                label.color = hintColor
                label.textSize = dp(10f) * fontScale
                canvas.drawText(hint, r.right - gap - dp(8f), r.top + gap + dp(12f), label)
            }
        }
    }

    /** The open-box mark Samsung draws on its space bar. */
    private fun drawSpaceMark(canvas: Canvas, r: RectF) {
        stroke.color = hintColor
        val half = dp(16f)
        val top = r.centerY() + dp(1f)
        val bottom = r.centerY() + dp(6f)
        canvas.drawLine(r.centerX() - half, top, r.centerX() - half, bottom, stroke)
        canvas.drawLine(r.centerX() - half, bottom, r.centerX() + half, bottom, stroke)
        canvas.drawLine(r.centerX() + half, bottom, r.centerX() + half, top, stroke)
    }

    /** Draws the enlarged letter or the pop-up, in this view's coordinates. Called by the overlay. */
    fun drawFloating(canvas: Canvas) {
        val open = popup
        if (open != null) {
            val box = RectF(open.cells.first().rect)
            open.cells.forEach { box.union(it.rect) }
            fill.color = floatColor
            canvas.drawRoundRect(box, radius, radius, fill)
            open.cells.forEachIndexed { index, cell ->
                if (index == open.selected) {
                    fill.color = accentColor
                    canvas.drawRoundRect(cell.rect, radius, radius, fill)
                }
                label.color = if (index == open.selected) onAccentColor else textColor
                label.textSize = dp(if (cell.text.length == 1) 20f else 14f) * fontScale
                canvas.drawText(cell.text, cell.rect.centerX(), cell.rect.centerY() - (label.ascent() + label.descent()) / 2f, label)
            }
            return
        }
        if (!preview) return
        for (touch in touches.values) {
            val key = touch.placed.key
            if (touch.done || key.kind != KeyKind.TEXT) continue
            val r = touch.placed.rect
            val w = maxOf(r.width(), dp(44f))
            val box = RectF(r.centerX() - w / 2f, r.top - r.height() - dp(4f), r.centerX() + w / 2f, r.top - dp(4f))
            box.offset(maxOf(0f, -box.left) - maxOf(0f, box.right - width), 0f)
            fill.color = floatColor
            canvas.drawRoundRect(box, radius, radius, fill)
            label.color = textColor
            label.textSize = dp(if (key.label.length == 1) 26f else 16f) * fontScale
            canvas.drawText(key.label, box.centerX(), box.centerY() - (label.ascent() + label.descent()) / 2f, label)
        }
    }

    // ---- touch ----

    private fun keyAt(x: Float, y: Float): Placed? {
        if (placed.isEmpty()) return null
        val row = placed[(y / (height.toFloat() / placed.size)).toInt().coerceIn(0, placed.size - 1)]
        // A touch in the side margin of a short row belongs to the nearest key.
        val keys = row.filter { it.key.kind != KeyKind.GAP }
        return keys.firstOrNull { x < it.rect.right } ?: keys.lastOrNull()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) return false
        val index = event.actionIndex
        val pointer = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger during a cursor gesture only means "select".
                if (cursorPointer != NO_POINTER) return true
                val open = popup
                if (open != null && open.pointer == NO_POINTER) {
                    // A pop-up left open: this press picks from it, or closes it and goes on as usual.
                    popup = null
                    val cell = open.cells.firstOrNull { it.rect.contains(event.getX(index), event.getY(index)) }
                    if (cell != null) {
                        feedback(open.touch.placed.key)
                        onKey(open.touch.placed.key, cell.text)
                        redraw()
                        return true
                    }
                }
                closePopup(commit = true)
                // Type whatever the other fingers are still holding first, to keep the order. With gestures
                // on, one key waits for a finger to lift, so two fingers can start a swipe without typing.
                if (!gestures || touches.values.count { !it.done } != 1) finishUpTo(Int.MAX_VALUE)
                val x = event.getX(index)
                val y = event.getY(index)
                val hit = keyAt(x, y) ?: return true
                feedback(hit.key)
                if (hit.key.kind == KeyKind.SHIFT) {
                    // Shift acts at once, so keys pressed while it is held are already shifted.
                    shiftPointer = pointer
                    shiftUsed = false
                    onKey(hit.key, "")
                } else {
                    if (shiftHeld) shiftUsed = true
                    val touch = Touch(hit, ++order, x, y)
                    touches[pointer] = touch
                    startHold(pointer, touch)
                }
            }
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                // Ends a held backspace, whose key press was already done when the finger came down.
                if (pointer == holdPointer) stopHold()
                if (pointer == cursorPointer) {
                    cursorPointer = NO_POINTER
                    touches.remove(pointer)
                } else if (pointer == shiftPointer) {
                    shiftPointer = NO_POINTER
                    if (shiftUsed) onShiftUsed()
                } else if (popup?.pointer == pointer) {
                    touches.remove(pointer)
                    val open = popup!!
                    val onKey = event.getY(index) >= open.touch.placed.rect.top
                    if (popupStays && onKey && open.touch.placed.key.alts.size > 1) open.pointer = NO_POINTER
                    else closePopup(commit = true)
                } else {
                    // Keys that waited behind this one are typed first.
                    touches[pointer]?.let { finishUpTo(it.order) }
                    touches.remove(pointer)
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        redraw()
        return true
    }

    private fun onMove(event: MotionEvent) {
        popup?.let { open ->
            val at = event.findPointerIndex(open.pointer)
            if (at >= 0) selectCell(open, event.getX(at), event.getY(at))
            return
        }
        for (i in 0 until event.pointerCount) touches[event.getPointerId(i)]?.let {
            it.x = event.getX(i)
            it.y = event.getY(i)
        }
        if (cursorPointer != NO_POINTER) {
            touches[cursorPointer]?.let { stepCursor(it, select = event.pointerCount > 1) }
            return
        }
        val live = touches.entries.filter { !it.value.done }
        val swipe = dp(SWIPE_DP)
        if (gestures && live.size == 2) {
            val (a, b) = live.map { it.value.x - it.value.startX }
            if (abs(a) > swipe && abs(b) > swipe && a * b > 0) {
                stopHold()
                live.forEach { it.value.done = true }
                if (a < 0) onUndo() else onRedo()
            }
            return
        }
        if (live.size != 1 || shiftHeld) return
        val (pointer, touch) = live[0]
        val dx = touch.x - touch.startX
        if (swipeVowels && touch.placed.key.kind == KeyKind.TEXT) {
            // The finger is on its way to a vowel, not holding the key.
            if (hypot(dx, touch.y - touch.startY) > dp(VOWEL_SWIPE_DP)) stopHold()
            return
        }
        if (abs(dx) < swipe || abs(dx) < 2 * abs(touch.y - touch.startY)) return
        if (touch.placed.key.kind == KeyKind.SPACE && spaceSwipesLanguage) {
            stopHold()
            touch.done = true
            onLanguageSwipe()
        } else if (gestures) {
            startCursor(pointer, touch)
        }
    }

    private fun startCursor(pointer: Int, touch: Touch) {
        stopHold()
        touch.done = true
        touch.stepX = touch.x
        touch.stepY = touch.y
        cursorPointer = pointer
    }

    private fun stepCursor(touch: Touch, select: Boolean) {
        val step = dp(CURSOR_STEP_DP)
        while (abs(touch.x - touch.stepX) >= step) {
            val direction = if (touch.x > touch.stepX) 1 else -1
            touch.stepX += direction * step
            onCursor(direction, 0, select)
        }
        // Lines are further apart than letters.
        while (abs(touch.y - touch.stepY) >= step * 2) {
            val direction = if (touch.y > touch.stepY) 1 else -1
            touch.stepY += direction * step * 2
            onCursor(0, direction, select)
        }
    }

    /** Vibrates by itself, because haptic feedback through the view has no strength to choose. The system still
     *  counts it as touch feedback and mutes it when the system's touch vibration is off. */
    private fun buzz() {
        if (!vibrate) return
        val (ms, amplitude) = BUZZES[vibrateStrength.coerceIn(0, BUZZES.lastIndex)]
        vibrator?.vibrate(VibrationEffect.createOneShot(ms, amplitude))
    }

    private fun feedback(key: Key) {
        buzz()
        if (sound) {
            val effect = when (key.kind) {
                KeyKind.BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
                KeyKind.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                KeyKind.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            // With a volume given, the sound plays even when the system's touch sounds are off.
            audio.playSoundEffect(effect, SOUND_VOLUME)
        }
    }

    private fun startHold(pointer: Int, touch: Touch) {
        stopHold()
        val key = touch.placed.key
        val action: Runnable = when {
            key.kind == KeyKind.BACKSPACE -> {
                // Backspace deletes at once and keeps deleting, faster and faster, while held.
                touch.done = true
                onKey(key, "")
                object : Runnable {
                    private var repeats = 0
                    override fun run() {
                        onKey(key, "")
                        // The key press may have ended the hold (for example by changing the keys).
                        if (holdAction === this) postDelayed(this, TypingRules.backspaceIntervalMs(repeats++, backspaceSpeed))
                    }
                }
            }
            key.kind == KeyKind.SPACE -> when (spaceHold) {
                SPACE_HOLD_CURSOR -> Runnable {
                    startCursor(pointer, touch)
                    buzz()
                    redraw()
                }
                SPACE_HOLD_VOICE -> Runnable {
                    touch.done = true
                    onVoice()
                }
                else -> return
            }
            key.alt != null -> Runnable {
                touch.done = true
                onKey(key, key.alt!!)
                redraw()
            }
            key.alts.isNotEmpty() -> Runnable {
                openPopup(pointer, touch)
                redraw()
            }
            else -> return
        }
        holdAction = action
        holdPointer = pointer
        postDelayed(action, holdMs)
    }

    private fun stopHold() {
        holdAction?.let { removeCallbacks(it) }
        holdAction = null
        holdPointer = NO_POINTER
    }

    /** Types the keys still held that were pressed no later than [order], oldest first. */
    private fun finishUpTo(order: Int) {
        touches.values.filter { !it.done && it.order <= order }.sortedBy { it.order }.forEach { finish(it) }
    }

    private fun finish(touch: Touch) {
        stopHold()
        if (touch.done) return
        touch.done = true
        val key = touch.placed.key
        onKey(key, key.label)
        val dx = touch.x - touch.startX
        val dy = touch.y - touch.startY
        if (swipeVowels && key.kind == KeyKind.TEXT && key.label.length == 1 && key.label[0] in 'ㄱ'..'ㅎ' && hypot(dx, dy) > dp(VOWEL_SWIPE_DP)) {
            // Eight directions, counted from the right and turning upwards.
            val turn = (Math.toDegrees(atan2(-dy, dx).toDouble()) / 45.0).roundToInt().mod(8)
            onKey(key, SWIPE_VOWELS[turn].toString())
        }
    }

    // ---- pop-up ----

    private fun openPopup(pointer: Int, touch: Touch) {
        touch.done = true
        val key = touch.placed.rect
        val cellW = maxOf(key.width(), dp(40f))
        val cellH = key.height() * 0.92f
        val alts = touch.placed.key.alts
        val widest = alts.maxOf { it.size }
        // Above the key, kept inside the keyboard's width.
        val left = (key.centerX() - widest * cellW / 2f).coerceIn(0f, maxOf(0f, width - widest * cellW))
        val top = key.top - dp(4f) - alts.size * cellH
        val cells = alts.flatMapIndexed { r, row ->
            // Shorter rows line up with the right edge, where the last row meets the key.
            val offset = (widest - row.size) * cellW
            row.mapIndexed { c, text ->
                Cell(text, RectF(left + offset + c * cellW, top + r * cellH, left + offset + (c + 1) * cellW, top + (r + 1) * cellH))
            }
        }
        val lastRow = cells.takeLast(alts.last().size)
        val nearest = lastRow.minBy { abs(it.rect.centerX() - key.centerX()) }
        popup = Popup(pointer, touch, cells, cells.indexOf(nearest))
    }

    private fun selectCell(open: Popup, x: Float, y: Float) {
        val top = open.cells.minOf { it.rect.top }
        val bottom = open.cells.maxOf { it.rect.bottom }
        // A finger still on the key counts as the bottom row.
        val cy = y.coerceIn(top, bottom - 1f)
        val next = open.cells.indices.minBy { i ->
            val r = open.cells[i].rect
            abs(r.centerX() - x) + if (cy >= r.top && cy < r.bottom) 0f else width.toFloat()
        }
        if (next != open.selected) {
            open.selected = next
            redraw()
        }
    }

    private fun closePopup(commit: Boolean) {
        val open = popup ?: return
        popup = null
        if (commit) onKey(open.touch.placed.key, open.cells[open.selected].text)
    }

    private fun cancelTouches() {
        stopHold()
        touches.clear()
        popup = null
        shiftPointer = NO_POINTER
        cursorPointer = NO_POINTER
    }

    override fun onDetachedFromWindow() {
        cancelTouches()
        super.onDetachedFromWindow()
    }

    companion object {
        const val SPACE_HOLD_CURSOR = 0
        const val SPACE_HOLD_VOICE = 1
        const val SPACE_HOLD_NONE = 2
        private const val NO_POINTER = -1
        private const val SOUND_VOLUME = 0.5f
        /** Length in milliseconds and amplitude (1 to 255) of a key press vibration: weak, normal, strong. */
        private val BUZZES = listOf(8L to 60, 12L to 130, 20L to 255)
        /** How far a finger must travel sideways before it counts as a swipe. */
        private const val SWIPE_DP = 36f
        private const val VOWEL_SWIPE_DP = 20f
        /** The vowel of each swipe direction: right, up-right, up, up-left, left, down-left, down, down-right. */
        private const val SWIPE_VOWELS = "ㅏㅣㅗㅡㅓㅣㅜㅡ"
        /** Finger travel for one cursor step. */
        private const val CURSOR_STEP_DP = 12f
    }
}

/** Sits over the toolbar and the keys and draws what [KeyboardView] floats above itself. Takes no touches. */
@SuppressLint("ViewConstructor")
class KeyOverlay(context: Context, private val keyboard: KeyboardView) : View(context) {
    private val mine = IntArray(2)
    private val theirs = IntArray(2)

    override fun onDraw(canvas: Canvas) {
        if (keyboard.visibility != VISIBLE) return
        getLocationInWindow(mine)
        keyboard.getLocationInWindow(theirs)
        canvas.translate((theirs[0] - mine[0]).toFloat(), (theirs[1] - mine[1]).toFloat())
        keyboard.drawFloating(canvas)
    }
}
