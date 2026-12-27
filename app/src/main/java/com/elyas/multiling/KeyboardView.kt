package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Custom keyboard view: draws the key grid, handles multi-touch typing
 * (rollover — a second finger can press before the first lifts, so fast
 * typing never drops letters), long-press popups with slide-to-select
 * alternates, key repeat, key preview and space-bar swipes.
 */
class KeyboardView(context: Context) : View(context) {

    interface Listener {
        fun onChar(text: String)
        /** Where the finger landed for this character, for the spatial model.
         *  Null when the character did not come from a tap (popup, autotext). */
        fun onCharTap(text: String, x: Float, y: Float) {}
        fun onSpecial(code: Int)
        fun onLangSwipe(forward: Boolean)
        fun onSpaceLongPress()
        fun onSymLongPress()
        fun onShiftLongPress()
        /** Delete has been held long enough to take whole words. */
        fun onDeleteWords(count: Int) = onSpecial(Keys.DELETE)
    }

    var listener: Listener? = null

    private companion object {
        /** The least time a touch shows: two frames, so that even the
         *  quickest tap is seen. There is no fade after it. At fifteen keys
         *  a second a fade leaves several keys lit behind the finger, and
         *  the keyboard looks late although it is not. */
        const val MIN_SHOW_MS = 32L
    }

    // ------------------------------------------------------------ theming
    /** Colours, shape and type of the keys; see [KbLook]. */
    var look: KbLook = KbLook.from(
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context), true, AppColor.PRESETS[0].seed)
        set(value) {
            field = value
            labelTypeface = if (value.vazir) Fonts.get(context) else Typeface.DEFAULT
            layoutKeys()
            invalidate()
        }

    private val labelColor get() = look.text

    // --------- language-switch flash (feedback for the space-bar swipe)
    private var langFlashText: String? = null
    private var langFlashAlpha = 0
    private var langFlashDx = 0f
    private var langFlashAnim: android.animation.ValueAnimator? = null

    /** Slide-in + fade pill over the space bar showing the new language, so
     *  a space-bar swipe visibly "scrolls" to the next language. */
    fun flashLanguage(name: String, forward: Boolean) {
        langFlashAnim?.cancel()
        langFlashText = name
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f)
        anim.duration = 650
        anim.addUpdateListener { va ->
            val t = va.animatedValue as Float
            // slide in from the swipe side during the first third…
            val slide = (1f - min(1f, t * 3f))
            langFlashDx = (if (forward) 1 else -1) * slide * 56f * density
            // …hold, then fade out over the last third
            langFlashAlpha =
                if (t < 0.66f) 255
                else (255 * (1f - (t - 0.66f) / 0.34f)).toInt().coerceIn(0, 255)
            invalidate()
        }
        anim.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                langFlashText = null
                langFlashAlpha = 0
                invalidate()
            }
        })
        anim.start()
        langFlashAnim = anim
    }

    // the flash must NEVER touch the shared key paints: a translucent alpha
    // left on fillPaint dims gradient-key shaders (keys turned colourless)
    private val flashFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flashTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }

    private fun drawLangFlash(canvas: Canvas) {
        val text = langFlashText ?: return
        if (langFlashAlpha <= 0) return
        val space = placed.firstOrNull { it.def.code == Keys.SPACE } ?: return
        val r = space.rect
        val cx = r.centerX() + langFlashDx
        val cy = r.centerY()
        flashTextPaint.textSize = r.height() * 0.42f
        val tw = flashTextPaint.measureText(text)
        val pw = tw + 28 * density
        val ph = r.height() * 0.86f
        val pill = RectF(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2)
        flashFillPaint.color = (look.spaceText and 0x00FFFFFF) or (langFlashAlpha shl 24)
        canvas.drawRoundRect(pill, ph / 2, ph / 2, flashFillPaint)
        flashTextPaint.color = (look.space.mean and 0x00FFFFFF) or (langFlashAlpha shl 24)
        val ty = cy - (flashTextPaint.descent() + flashTextPaint.ascent()) / 2
        canvas.drawText(text, cx, ty, flashTextPaint)
    }

    /** Two-colour key gradient with selectable shape and direction. */
    private fun makeGradient(r: RectF, f: Fill): android.graphics.Shader {
        val c1 = f.c1; val c2 = f.c2; val dir = f.dir
        return when (f.style) {
            "radial" -> android.graphics.RadialGradient(
                r.centerX(), r.centerY(), max(r.width(), r.height()) * 0.72f,
                c1, c2, android.graphics.Shader.TileMode.CLAMP
            )
            "sweep" -> android.graphics.SweepGradient(
                r.centerX(), r.centerY(), intArrayOf(c1, c2, c1), null
            )
            else -> {
                val x0: Float; val y0: Float; val x1: Float; val y1: Float
                when (dir) {
                    "h" -> { x0 = r.left; y0 = r.top; x1 = r.right; y1 = r.top }
                    "d1" -> { x0 = r.left; y0 = r.top; x1 = r.right; y1 = r.bottom }
                    "d2" -> { x0 = r.left; y0 = r.bottom; x1 = r.right; y1 = r.top }
                    else -> { x0 = r.left; y0 = r.top; x1 = r.left; y1 = r.bottom }
                }
                android.graphics.LinearGradient(
                    x0, y0, x1, y1, c1, c2, android.graphics.Shader.TileMode.CLAMP
                )
            }
        }
    }

    /**
     * Key height in dp. Kept as a Float internally so the live resize drag
     * can grow the keyboard continuously instead of stepping a dp at a time;
     * [keyHeightDp] stays an Int for all the existing callers.
     */
    var keyHeightDpF: Float = 52f
    var keyHeightDp: Int
        get() = kotlin.math.round(keyHeightDpF).toInt()
        set(value) { keyHeightDpF = value.toFloat() }

    var arrowRowScale: Float = 1f
    var spaceSwipeEnabled: Boolean = true
    var longPressTimeout: Long = 200
    var shiftState: Int = 0 // 0 off, 1 once, 2 locked
    /** Shift is on because a sentence begins, not because it was pressed:
     *  the letters show it, the key itself stays as it is. */
    var shiftAuto = false

    private val density = resources.displayMetrics.density

    // ------------------------------------------------------------- key data
    private class PlacedKey(val def: KeyDef, val rect: RectF, val displayLabel: String) {
        /** the key's gradient, built once per layout rather than per frame */
        var shader: android.graphics.Shader? = null
        /** a quick tap stays lit until then, see [MIN_SHOW_MS] */
        var shownUntil = 0L
    }

    private var rows: List<List<KeyDef>> = emptyList()
    private var displayRows: List<List<String>> = emptyList()
    private var placed: ArrayList<PlacedKey> = ArrayList()

    fun setKeyboard(rows: List<List<KeyDef>>, displayRows: List<List<String>>) {
        this.rows = rows
        this.displayRows = displayRows
        pointers.clear()
        dismissPopups()
        requestLayout()
        layoutKeys()
        invalidate()
        a11y.invalidateRoot()
    }

    // ------------------------------------------------------- screen reader
    private val a11y = KeyA11y(this)
    init {
        androidx.core.view.ViewCompat.setAccessibilityDelegate(this, a11y)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    /** What a key is called aloud; the IME knows the language and the page. */
    var nameOf: ((KeyDef, String) -> String)? = null

    val keyCount get() = placed.size
    fun keyIndexAt(x: Float, y: Float): Int =
        if (inputBlocked || y >= height - paddingBottom) -1 else keyAt(x, y)?.let { placed.indexOf(it) } ?: -1
    fun keyName(i: Int): String = placed.getOrNull(i)?.let { nameOf?.invoke(it.def, it.displayLabel) ?: it.displayLabel } ?: ""
    fun keyBounds(i: Int, out: android.graphics.Rect): Boolean {
        val r = placed.getOrNull(i)?.rect ?: return false
        out.set(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
        return true
    }

    /** What holding the key gives, or null when it gives nothing. */
    fun holdName(i: Int): String? {
        val k = placed.getOrNull(i)?.def ?: return null
        return when {
            helpMode && KeyHelp.has(k.code) -> context.getString(R.string.a11y_hold_help)
            k.code == Keys.SPACE -> context.getString(R.string.menu_langs)
            k.code == Keys.SYM || k.code == Keys.ABC -> context.getString(R.string.a11y_hold_menu)
            k.code == Keys.SHIFT -> context.getString(R.string.a11y_caps)
            k.code == Keys.DELETE -> context.getString(R.string.a11y_delete_word)
            k.popupChars(shiftState > 0).isNotEmpty() -> context.getString(R.string.a11y_hold_more)
            else -> null
        }
    }

    /** The screen reader pressed a key. */
    fun pressKey(i: Int): Boolean {
        if (inputBlocked) return false
        if (gridPopup != null || helpPopup != null) { dismissPopups(); return true }
        emit(placed.getOrNull(i) ?: return false)
        return true
    }

    /** The screen reader held a key: what slides under a finger otherwise
     *  opens as a list to pick from. */
    fun holdKey(i: Int): Boolean {
        val k = placed.getOrNull(i)?.def ?: return false
        if (inputBlocked) return false
        when {
            helpMode && KeyHelp.has(k.code) -> showHelp(k.code)
            k.code == Keys.SPACE -> listener?.onSpaceLongPress()
            k.code == Keys.SYM || k.code == Keys.ABC -> listener?.onSymLongPress()
            k.code == Keys.SHIFT -> listener?.onShiftLongPress()
            k.code == Keys.DELETE -> listener?.onDeleteWords(1)
            else -> {
                val chars = k.popupChars(shiftState > 0)
                if (chars.isEmpty()) return false
                showGridMenu(chars, initial = -1, cols = 5) { listener?.onChar(chars[it]) }
            }
        }
        return true
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        // before Android 10 the screen reader cannot tell that this is a
        // keyboard, so the key under the lifted finger is typed here
        if (android.os.Build.VERSION.SDK_INT < 29 && event.action == MotionEvent.ACTION_HOVER_EXIT) {
            val i = keyIndexAt(event.x, event.y)
            if (i >= 0 && event.y >= 0f) pressKey(i)
        }
        return a11y.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)
    }

    // -------------------------------------------------------------- paints
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.DEFAULT
    }

    /**
     * Typeface for key labels, hints and the language flash — the system
     * font by default, Vazirmatn when the user picks it in Look settings.
     */
    /** Landscape: size labels as if rows were at least this tall (dp). */
    var minLabelRowDp: Float = 0f

    var labelTypeface: Typeface = Typeface.DEFAULT
        set(value) {
            if (field === value) return
            field = value
            textPaint.typeface = value
            hintPaint.typeface = value
            flashTextPaint.typeface = value
            invalidate()
        }

    // --------------------------------------------------- multi-touch state
    private class PointerState(
        val id: Int,
        var key: PlacedKey?,
        val downX: Float,
        val downY: Float
    ) {
        val downAt = android.os.SystemClock.uptimeMillis()
        var committed = false      // already emitted (rollover flush)
        var longPressFired = false
        var spaceSwiped = false
        var swipeDir = 0
        var cancelled = false
    }

    private val pointers = HashMap<Int, PointerState>()
    private var longPressPointerId = -1
    private var repeatPointerId = -1
    /** How often the held key has repeated; see [DeleteRamp]. */
    private var repeats = 0

    private val handler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable { onLongPress() }
    private val repeatRunnable = object : Runnable {
        override fun run() {
            val st = pointers[repeatPointerId] ?: return
            val key = st.key ?: return
            if (!key.def.repeatable || st.cancelled) return
            if (key.def.code == Keys.DELETE) {
                val since = android.os.SystemClock.uptimeMillis()
                val i = repeats++
                val words = DeleteRamp.words(i)
                if (words == 0) emit(key) else listener?.onDeleteWords(words)
                handler.postDelayed(this, DeleteRamp.rest(DeleteRamp.pause(i), since))
            } else {
                emit(key)
                handler.postDelayed(this, 50)
            }
        }
    }

    // -------------------------------------------------------------- popups
    private var previewPopup: PopupWindow? = null
    private var altPopup: PopupWindow? = null
    private var altViews: List<TextView> = emptyList()
    private var altChars: List<String> = emptyList()
    private var altIndex = 0
    private var altPopupLeftInView = 0f
    private var altPopupTopInView = 0f
    private var altCellWidth = 0f
    private var altCellHeight = 0f
    private var altCols = 1

    // slide-to-select grid menu (long-press on 123, language menu)
    private var gridPopup: PopupWindow? = null
    private var gridViews: List<TextView> = emptyList()
    private var gridCount = 0
    private var gridHandler: ((Int) -> Unit)? = null
    private var gridCols = 3
    private var gridIndex = -1
    private var gridLeftInView = 0f
    private var gridTopInView = 0f
    private var gridCellW = 0f
    private var gridCellH = 0f

    private fun isArrowRow(row: List<KeyDef>): Boolean =
        row.isNotEmpty() && row.all { it.code in Keys.ARROW_RIGHT..Keys.ARROW_UP }

    private fun rowHeightPx(row: List<KeyDef>): Float {
        // fractional height -> the live resize drag grows smoothly
        val base = keyHeightDpF * density
        return if (isArrowRow(row)) base * arrowRowScale else base
    }

    // ------------------------------------------------------------- measure
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        var h = (paddingTop + paddingBottom).toFloat()
        for (row in rows) h += rowHeightPx(row)
        // round rather than truncate: during a live resize this is the only
        // place the fractional height collapses to pixels
        val height = max(
            Math.round(keyHeightDpF * density),
            Math.round(h)
        )
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layoutKeys()
    }

    /** Samsung-style split keyboard: halves pushed to the screen edges with
     *  an empty middle area — for tablets and unfolded foldables. */
    var splitMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            layoutKeys()
            invalidate()
        }

    private fun layoutKeys() {
        placed = ArrayList()
        keyBoxCache = null
        if (rows.isEmpty() || width == 0) return
        val gap = look.gapDp * density
        val sidePad = look.gapDp * density
        val splitGap = if (splitMode) width * 0.22f else 0f
        var y = paddingTop.toFloat()
        for ((ri, row) in rows.withIndex()) {
            val rowH = rowHeightPx(row)
            val totalW = row.sumOf { it.width.toDouble() }.toFloat()
            val unit = (width - 2 * sidePad - splitGap) / totalW
            var x = sidePad
            val half = totalW / 2f
            var acc = 0f
            var gapDone = splitGap == 0f
            for ((ki, key) in row.withIndex()) {
                val w = key.width * unit
                val label = displayRows.getOrNull(ri)?.getOrNull(ki) ?: key.label
                if (!gapDone && acc >= half - 0.01f) {
                    // the row's midpoint: leave the split area empty
                    x += splitGap
                    gapDone = true
                }
                if (!gapDone && key.code == Keys.SPACE && acc + key.width > half) {
                    // the space bar spans the middle: split it in two halves
                    val leftW = (half - acc) * unit
                    val rightW = w - leftW
                    if (leftW > gap * 3) {
                        placed.add(PlacedKey(key,
                            RectF(x + gap, y + gap, x + leftW - gap, y + rowH - gap), label))
                    }
                    x += leftW + splitGap
                    if (rightW > gap * 3) {
                        placed.add(PlacedKey(key,
                            RectF(x + gap, y + gap, x + rightW - gap, y + rowH - gap), label))
                    }
                    x += rightW
                    acc += key.width
                    gapDone = true
                    continue
                }
                val rect = RectF(x + gap, y + gap, x + w - gap, y + rowH - gap)
                placed.add(PlacedKey(key, rect, label))
                x += w
                acc += key.width
            }
            y += rowH
        }
    }

    // ---------------------------------------------------------------- draw
    private fun roleOf(k: KeyDef): Int = when {
        k.role != 0 -> k.role
        k.code == Keys.ENTER -> Keys.ROLE_ACTION
        k.code == 0 -> Keys.ROLE_LETTER
        else -> Keys.ROLE_FUNCTION
    }

    /** Which part of the look lies at a point: a Keys.ROLE_*, or 0 for the
     *  background between the keys. */
    fun roleAt(x: Float, y: Float): Int {
        val k = placed.firstOrNull { it.rect.contains(x, y) } ?: return 0
        return if (k.def.code == Keys.SPACE) (if (look.space === look.key) Keys.ROLE_LETTER else Keys.ROLE_FUNCTION)
            else roleOf(k.def)
    }

    override fun onDraw(canvas: Canvas) {
        val lk = look
        canvas.drawColor(lk.bg)
        val radius = lk.radiusDp * density
        val now = android.os.SystemClock.uptimeMillis()
        var lingering = false
        borderPaint.strokeWidth = lk.strokeDp * density
        val inset = lk.strokeDp * density / 2f
        for (pk in placed) {
            val key = pk.def
            val r = pk.rect
            val isSpace = key.code == Keys.SPACE
            val role = roleOf(key)
            val fill = when {
                isSpace -> lk.space
                role == Keys.ROLE_ACTION -> lk.action
                role == Keys.ROLE_FUNCTION -> lk.fn
                else -> lk.key
            }
            val label = when {
                isSpace -> lk.spaceText
                role == Keys.ROLE_ACTION -> lk.actionText
                role == Keys.ROLE_FUNCTION -> lk.fnText
                else -> lk.text
            }
            var hintCol = when {
                isSpace -> lk.spaceText
                role == Keys.ROLE_ACTION -> lk.actionHint
                role == Keys.ROLE_FUNCTION -> lk.fnHint
                else -> lk.hint
            }
            // shift on: the key is inverted, which reads as "on" in every theme
            val lit = key.code == Keys.SHIFT && shiftState > 0 && !shiftAuto
            if (lk.shadowDp > 0f && android.graphics.Color.alpha(fill.c1) > 200) {
                fillPaint.shader = null
                fillPaint.color = lk.shadow
                val s = lk.shadowDp * density
                shadowRect.set(r.left, r.top + s, r.right, r.bottom + s)
                canvas.drawRoundRect(shadowRect, radius, radius, fillPaint)
            }
            if (lit) {
                fillPaint.shader = null
                fillPaint.color = if (lk.fnText == lk.accent) lk.fn.mean else litFill(lk)
            } else if (fill.c2 != 0) {
                val sh = pk.shader ?: makeGradient(r, fill).also { pk.shader = it }
                fillPaint.color = 0xFF000000.toInt()   // full alpha: it scales the shader
                fillPaint.shader = sh
            } else {
                fillPaint.shader = null
                fillPaint.color = fill.c1
            }
            canvas.drawRoundRect(r, radius, radius, fillPaint)
            fillPaint.shader = null

            // the touch: on while held, off the moment the finger leaves
            val held = isHeld(pk)
            if (held || now < pk.shownUntil) {
                fillPaint.color = lk.pressed(fill, label) or (0xFF shl 24)
                canvas.drawRoundRect(r, radius, radius, fillPaint)
                if (!held) lingering = true
            }

            if (lk.strokeDp > 0f) {
                borderPaint.color = lk.stroke
                shadowRect.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
                canvas.drawRoundRect(shadowRect, max(0f, radius - inset), max(0f, radius - inset), borderPaint)
            }

            val textColor = if (lit) onLit(lk) else label
            if (lit) hintCol = textColor
            drawFace(canvas, pk, textColor)

            if (key.code == Keys.SHIFT && shiftState == 2) {
                fillPaint.color = textColor
                val w = r.height() * 0.20f
                val y = r.centerY() + r.height() * 0.30f
                shadowRect.set(r.centerX() - w, y, r.centerX() + w, y + 2.4f * density)
                canvas.drawRoundRect(shadowRect, 2 * density, 2 * density, fillPaint)
            }

            // hint (top corner): drawn icon or small text
            if (key.hintIcon == Keys.ICON_MIC) {
                drawMicIcon(canvas, r.right - 9 * density - radius * 0.18f, r.top + 11 * density, r.height() * 0.11f, hintCol)
            } else if (lk.hints && (key.code == 0 || key.hint != null) && key.icon == 0) {
                val hint = key.hint ?: key.shifted ?: key.alternates.firstOrNull()
                if (hint != null && (shiftState == 0 || key.code != 0)) {
                    hintPaint.textSize = r.height() * 0.24f * lk.fontScale * lk.hintScale
                    hintPaint.color = hintCol
                    canvas.drawText(hint, r.right - 4 * density - radius * 0.18f,
                        r.top + hintPaint.textSize + 2 * density, hintPaint)
                }
            }
        }

        drawLangFlash(canvas)

        // low-brightness scrim under an open menu (the menu itself is a
        // separate popup window above, so it stays fully bright)
        if (menuDim) canvas.drawColor(0x78000000)
        if (lingering) postInvalidateOnAnimation()
    }

    private val shadowRect = RectF()

    private fun litFill(lk: KbLook): Int =
        if (androidx.core.graphics.ColorUtils.calculateContrast(lk.accent, lk.fn.mean or (0xFF shl 24)) > 1.6) lk.accent
        else lk.fnText or (0xFF shl 24)

    private fun onLit(lk: KbLook): Int =
        if (litFill(lk) == lk.accent) lk.onAccent else lk.fn.mean or (0xFF shl 24)

    private fun isHeld(pk: PlacedKey): Boolean {
        // a letter already typed because the next finger came down is over,
        // even if its own finger is still on the glass
        for (st in pointers.values)
            if (st.key === pk && !st.cancelled && !(st.committed && pk.def.code == 0 && !pk.def.repeatable)) return true
        return false
    }

    /** The key's icon, its letter, or an icon with a caption under it. */
    private fun drawFace(canvas: Canvas, pk: PlacedKey, color: Int) {
        val key = pk.def
        val r = pk.rect
        val scale = look.fontScale
        val cx = r.centerX()
        val iconRes = if (key.icon != 0) key.icon else iconForKey(pk)
        val icon = if (iconRes != 0) getIcon(iconRes) else null
        val captioned = icon != null && key.icon != 0 && pk.displayLabel.isNotEmpty()
        if (icon != null) {
            val size = if (captioned) (r.height() * 0.36f).toInt().coerceAtMost((19 * density).toInt())
                else if (helpMode && key.role != Keys.ROLE_LETTER) (r.height() * 0.36f).toInt().coerceAtMost((21 * density).toInt())
                else (r.height() * (if (key.role == Keys.ROLE_LETTER && key.code != 0) 0.62f else 0.44f) * scale).toInt()
            val icy = if (captioned) r.centerY() - r.height() * 0.11f else r.centerY()
            val l = (cx - size / 2f).toInt(); val t = (icy - size / 2f).toInt()
            icon.setBounds(l, t, l + size, t + size)
            androidx.core.graphics.drawable.DrawableCompat.setTint(icon, color)
            icon.draw(canvas)
            if (!captioned) return
        }
        // main label — shrink to fit wide labels (menu keys etc.)
        val ratio = when {
            captioned -> 0.17f
            helpMode -> 0.24f
            key.code != 0 -> 0.36f
            else -> 0.46f
        }
        var base = r.height() * ratio
        if (minLabelRowDp > 0f && !captioned) {
            // size the letter as for a taller row, but keep it inside the key
            base = min(r.height() * 0.68f, max(base, minLabelRowDp * density * ratio))
        }
        var size = if (captioned) min(base, 10.5f * density) else base * scale
        textPaint.textSize = size
        val maxW = r.width() * 0.9f
        val measured = textPaint.measureText(pk.displayLabel)
        if (measured > maxW && measured > 0) {
            size *= maxW / measured
            textPaint.textSize = size
        }
        // the caption steps back behind the icon
        textPaint.color = if (captioned) androidx.core.graphics.ColorUtils.setAlphaComponent(color, 0xC8) else color
        val mid = if (captioned) r.centerY() + r.height() * 0.24f else r.centerY()
        canvas.drawText(pk.displayLabel, cx, mid - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
    }

    private val iconCache = HashMap<Int, android.graphics.drawable.Drawable?>()

    private fun getIcon(res: Int): android.graphics.drawable.Drawable? =
        iconCache.getOrPut(res) {
            try {
                androidx.appcompat.content.res.AppCompatResources
                    .getDrawable(context, res)?.mutate()
            } catch (_: Exception) { null }
        }

    /** Map a special key's code to a round-fill icon (0 = draw text label). */
    private fun iconForKey(pk: PlacedKey): Int = when (pk.def.code) {
        Keys.SHIFT -> R.drawable.ic_key_shift
        Keys.UNDO -> R.drawable.ic_key_undo
        Keys.REDO -> R.drawable.ic_key_redo
        Keys.DELETE -> R.drawable.ic_key_backspace
        Keys.ENTER -> if (pk.displayLabel == "↵") R.drawable.ic_key_enter else 0
        Keys.ARROW_UP -> R.drawable.ic_key_arrow_up
        Keys.ARROW_DOWN -> R.drawable.ic_key_arrow_down
        Keys.ARROW_LEFT -> R.drawable.ic_key_arrow_left
        Keys.ARROW_RIGHT -> R.drawable.ic_key_arrow_right
        Keys.LANG_CYCLE -> R.drawable.ic_key_lang
        else -> 0
    }

    private val micPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Small microphone glyph drawn with primitives (no emoji). */
    private fun drawMicIcon(canvas: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val p = micPaint
        p.color = color
        p.style = Paint.Style.FILL
        // capsule body
        canvas.drawRoundRect(
            RectF(cx - s * 0.32f, cy - s * 0.95f, cx + s * 0.32f, cy + s * 0.15f),
            s * 0.32f, s * 0.32f, p
        )
        // cradle arc
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.16f
        canvas.drawArc(
            RectF(cx - s * 0.62f, cy - s * 0.55f, cx + s * 0.62f, cy + s * 0.55f),
            20f, 140f, false, p
        )
        // stem + base
        canvas.drawLine(cx, cy + s * 0.55f, cx, cy + s * 0.85f, p)
        canvas.drawLine(cx - s * 0.35f, cy + s * 0.9f, cx + s * 0.35f, cy + s * 0.9f, p)
    }

    // --------------------------------------------------------------- touch
    @SuppressLint("ClickableViewAccessibility")
    /** While true (resize mode) the keys ignore every touch. */
    var inputBlocked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) {
                pointers.clear()
                dismissPopups()
                invalidate()
            }
        }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (inputBlocked) return true
        // The bottom padding is the navigation gap — the strip where the
        // system draws its hide-keyboard and switch-keyboard buttons. This
        // view is padded DOWN over that strip, so without this check every
        // press on those buttons was eaten here and never reached them.
        // Nothing of ours is drawn there, so hand the touch back.
        if (paddingBottom > 0 && event.actionMasked == MotionEvent.ACTION_DOWN &&
            event.y >= height - paddingBottom && pointers.isEmpty()
        ) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                val id = event.getPointerId(index)
                onPointerDown(id, event.getX(index), event.getY(index))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    onPointerMove(id, event.getX(i), event.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                val id = event.getPointerId(index)
                onPointerUp(id)
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTimers()
                pointers.clear()
                dismissPopups()
                invalidate()
            }
        }
        return true
    }

    private fun onPointerDown(id: Int, x: Float, y: Float) {
        if (helpPopup != null) {
            dismissHelp()
            pointers[id] = PointerState(id, null, x, y)
            return
        }
        // a tap outside an open (tap-mode) grid menu just dismisses it
        if (gridPopup != null && longPressPointerId == -1) {
            dismissGridPopup()
            pointers[id] = PointerState(id, null, x, y)
            return
        }
        // Rollover: a new finger flushes any still-held character keys so
        // fast typing never loses the previous letter.
        if (altPopup != null) {
            // a second tap while the alternates popup is open commits nothing
            dismissAltPopup()
        }
        for (st in pointers.values) {
            val k = st.key ?: continue
            if (!st.committed && !st.longPressFired && !st.cancelled &&
                k.def.code == 0 && !st.spaceSwiped
            ) {
                emit(k, st)
                st.committed = true
            }
        }
        if (longPressPointerId != -1) {
            handler.removeCallbacks(longPressRunnable)
            longPressPointerId = -1
            dismissPreview()
        }

        // the light moves to the new key at once
        for (pk in placed) pk.shownUntil = 0L
        val key = keyAt(x, y)
        val st = PointerState(id, key, x, y)
        pointers[id] = st
        if (key == null) return
        invalidate()

        if (key.def.repeatable) {
            emit(key)
            st.committed = true
            repeatPointerId = id
            repeats = 0
            handler.postDelayed(repeatRunnable, DeleteRamp.START_MS)
        } else {
            longPressPointerId = id
            // a slow tap must still do its work: the help waits longer
            val wait = if (helpMode && KeyHelp.has(key.def.code)) max(longPressTimeout, 450L) else longPressTimeout
            handler.postDelayed(longPressRunnable, wait)
            if (look.preview && key.def.code == 0 && key.def.icon == 0) {
                showPreview(key)
                previewPointerId = id
            } else dismissPreview()
        }
    }

    private fun onPointerMove(id: Int, x: Float, y: Float) {
        val st = pointers[id] ?: return
        val key = st.key ?: return
        if (st.cancelled || st.committed) return

        if (gridPopup != null && id == longPressPointerId) {
            updateGridSelection(x, y)
            return
        }
        if (altPopup != null && id == longPressPointerId) {
            updateAltSelection(x, y)
            return
        }
        if (key.def.code == Keys.SPACE && spaceSwipeEnabled) {
            val dx = x - st.downX
            if (abs(dx) > 40 * density) {
                st.spaceSwiped = true
                st.swipeDir = if (dx < 0) -1 else 1
                if (id == longPressPointerId) {
                    handler.removeCallbacks(longPressRunnable)
                    longPressPointerId = -1
                }
            }
            return
        }
        // Cancel only when the finger really leaves the key area — small
        // slides during fast typing must not drop the letter.
        val slack = keyHeightDp * density * 0.7f
        val dx = max(0f, max(key.rect.left - x, x - key.rect.right))
        val dy = max(0f, max(key.rect.top - y, y - key.rect.bottom))
        if (dx > slack || dy > slack) {
            st.cancelled = true
            if (id == longPressPointerId) {
                handler.removeCallbacks(longPressRunnable)
                longPressPointerId = -1
                dismissPreview()
            }
            if (id == repeatPointerId) {
                handler.removeCallbacks(repeatRunnable)
                repeatPointerId = -1
            }
            invalidate()
        }
    }

    private fun onPointerUp(id: Int) {
        val st = pointers.remove(id) ?: return
        if (!st.committed) st.key?.shownUntil = st.downAt + MIN_SHOW_MS
        if (id == longPressPointerId) {
            handler.removeCallbacks(longPressRunnable)
            longPressPointerId = -1
        }
        if (id == repeatPointerId) {
            handler.removeCallbacks(repeatRunnable)
            repeatPointerId = -1
        }
        // with two thumbs the next letter may be down already: its preview stays
        if (id == previewPointerId) dismissPreview()

        val key = st.key
        if (gridPopup != null && st.longPressFired) {
            commitGridSelection()
        } else if (altPopup != null && st.longPressFired) {
            commitAltSelection()
        } else if (key != null && !st.longPressFired && !st.committed && !st.cancelled) {
            if (key.def.code == Keys.SPACE && st.spaceSwiped) {
                listener?.onLangSwipe(st.swipeDir < 0)
            } else {
                emit(key, st)
            }
        }
        invalidate()
    }

    private fun cancelTimers() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(repeatRunnable)
        longPressPointerId = -1
        repeatPointerId = -1
    }

    private fun keyAt(rawX: Float, rawY: Float): PlacedKey? {
        // Correct for where this user's fingers actually land before deciding
        // which key was pressed. The offset is learned from their own taps
        // and stays zero until there is enough of it to mean anything, so a
        // fresh install behaves exactly as before.
        var x = rawX
        var y = rawY
        val cal = calibration
        if (cal != null && placed.isNotEmpty()) {
            val ref = placed.firstOrNull { it.def.code == 0 } ?: placed[0]
            x -= cal.shiftXFrac() * (ref.rect.width() / 2f)
            y -= cal.shiftYFrac() * (ref.rect.height() / 2f)
        }
        for (pk in placed) {
            if (pk.rect.contains(x, y)) return pk
        }
        // be forgiving: snap touches in the gaps to the nearest key
        var best: PlacedKey? = null
        var bestDist = Float.MAX_VALUE
        for (pk in placed) {
            val dx = max(0f, max(pk.rect.left - x, x - pk.rect.right))
            val dy = max(0f, max(pk.rect.top - y, y - pk.rect.bottom))
            val d = dx * dx + dy * dy
            if (d < bestDist) { bestDist = d; best = pk }
        }
        return if (bestDist < (16 * density) * (16 * density)) best else null
    }

    private fun emit(key: PlacedKey, st: PointerState? = null) {
        if (key.def.code == 0) {
            // hand the touch point over BEFORE the character, so the listener
            // can attach it to the letter it is about to receive
            if (st != null && key.displayLabel.length == 1) {
                // where in the key the finger landed; the IME teaches the
                // touch model with it only once the letter proves right
                lastTapOffX = (st.downX - key.rect.centerX()) / (key.rect.width() / 2f)
                lastTapOffY = (st.downY - key.rect.centerY()) / (key.rect.height() / 2f)
                listener?.onCharTap(key.displayLabel, st.downX, st.downY)
            }
            listener?.onChar(key.displayLabel)
        } else listener?.onSpecial(key.def.code)
    }

    /** Learns this user's systematic touch offset; set by the IME. */
    var calibration: TouchCalibration? = null

    /** Offset of the last letter tap from its key's centre, in half-key
     *  units (read by the IME in onCharTap). */
    var lastTapOffX = 0f
    var lastTapOffY = 0f

    /**
     * The letter keys of the current layout, for the decoder's spatial model.
     * Only single-character keys — the decoder reasons about letters.
     */
    fun letterKeyBoxes(): List<SpatialModel.KeyBox> {
        keyBoxCache?.let { return it }
        val out = ArrayList<SpatialModel.KeyBox>(placed.size)
        for (pk in placed) {
            if (pk.def.code != 0 || pk.displayLabel.length != 1) continue
            out.add(
                SpatialModel.KeyBox(
                    pk.displayLabel[0],
                    pk.rect.centerX(), pk.rect.centerY(),
                    pk.rect.width() / 2f, pk.rect.height() / 2f
                )
            )
        }
        keyBoxCache = out
        return out
    }

    /** Rebuilt only when the keys move, not on every keystroke. */
    private var keyBoxCache: List<SpatialModel.KeyBox>? = null

    // ---------------------------------------------------------- long press
    private fun onLongPress() {
        val id = longPressPointerId
        longPressPointerId = -1
        val st = pointers[id] ?: return
        val key = st.key ?: return
        if (st.cancelled || st.committed || st.spaceSwiped) return

        if (helpMode && KeyHelp.has(key.def.code)) {
            st.longPressFired = true
            showHelp(key.def.code)
            return
        }
        if (key.def.code == Keys.SPACE) {
            st.longPressFired = true
            longPressPointerId = id // keep tracking this pointer for the menu
            dismissPreview()
            listener?.onSpaceLongPress()
            return
        }
        if (key.def.code == Keys.SYM || key.def.code == Keys.ABC) {
            // the corner key opens the panel menu in EVERY mode, whether it
            // currently reads ۱۲۳/?123 or ابت
            st.longPressFired = true
            longPressPointerId = id // keep tracking this pointer for the grid
            dismissPreview()
            listener?.onSymLongPress()
            return
        }
        if (key.def.code == Keys.SHIFT) {
            // holding shift = caps lock
            st.longPressFired = true
            dismissPreview()
            listener?.onShiftLongPress()
            return
        }
        val chars = key.def.popupChars(shiftState > 0)
        if (chars.isEmpty()) return
        st.longPressFired = true
        longPressPointerId = id // keep tracking this pointer for the popup
        dismissPreview()
        showAltPopup(key, chars)
    }

    private fun showAltPopup(key: PlacedKey, chars: List<String>) {
        // multi-row grid popup, like classic multilingual keyboards:
        // slide over any cell (also up/down between rows) and release
        val cols = min(chars.size, 6)
        val rowsCount = (chars.size + cols - 1) / cols
        var cellW = max(key.rect.width(), 46 * density)
        cellW = min(cellW, (width - 8 * density) / cols)
        val cellH = min(key.rect.height(), keyHeightDp * density)

        val container = LinearLayout(context)
        container.orientation = LinearLayout.VERTICAL
        container.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val bg = GradientDrawable()
        bg.setColor(look.popup or (0xFF shl 24))
        bg.cornerRadius = popupRadius()
        container.background = bg
        container.elevation = 6 * density
        val views = ArrayList<TextView>()
        var i = 0
        for (r in 0 until rowsCount) {
            val rowLayout = LinearLayout(context)
            rowLayout.orientation = LinearLayout.HORIZONTAL
            rowLayout.layoutDirection = View.LAYOUT_DIRECTION_LTR
            for (c in 0 until cols) {
                if (i >= chars.size) break
                val tv = TextView(context)
                tv.text = chars[i]
                tv.gravity = Gravity.CENTER
                tv.setTextColor(look.onPopup)
                tv.textSize = if (chars[i].length > 2) 14f else 22f
                tv.typeface = labelTypeface
                tv.maxLines = 1
                tv.layoutParams = LinearLayout.LayoutParams(cellW.toInt(), cellH.toInt())
                rowLayout.addView(tv)
                views.add(tv)
                i++
            }
            container.addView(rowLayout)
        }
        altViews = views
        altChars = chars
        altCellWidth = cellW
        altCellHeight = cellH
        altCols = cols
        val totalW = cellW * cols
        val totalH = cellH * rowsCount
        // first cell starts above the pressed key so the initial highlight
        // sits on the advertised hint character
        var left = key.rect.centerX() - cellW / 2
        left = min(max(4 * density, left), width - totalW - 4 * density)
        altPopupLeftInView = left
        val top = max(4 * density - totalH + cellH, key.rect.top - totalH - 8 * density)
        altPopupTopInView = top
        altIndex = 0
        highlightAlt()

        val popup = PopupWindow(container, totalW.toInt(), totalH.toInt(), false)
        popup.isClippingEnabled = false
        val loc = IntArray(2)
        getLocationInWindow(loc)
        popup.showAtLocation(
            this, Gravity.NO_GRAVITY,
            (loc[0] + left).toInt(), (loc[1] + top).toInt()
        )
        altPopup = popup
    }

    /**
     * Slide-to-select menu grid: while the finger that opened it is still
     * down, glide over an item and release to activate it (the [initial]
     * item is pre-highlighted, so releasing in place activates it).
     * The cells are also tappable, so the same grid works after the
     * finger has lifted (e.g. the language menu opened from this menu).
     */
    fun showGridMenu(
        labels: List<String>,
        initial: Int = 0,
        cols: Int = 3,
        icons: List<Int>? = null,
        onSelect: (Int) -> Unit
    ) {
        dismissPopups()
        gridCols = cols
        gridHandler = onSelect
        val rowsCount = (labels.size + cols - 1) / cols
        gridCellW = (width * (if (cols == 1) 0.45f else 0.9f)) / cols
        gridCellH = keyHeightDp * density *
            (if (cols == 1) 0.72f else if (icons != null) 1.18f else 1f)
        val totalW = gridCellW * cols
        val totalH = gridCellH * rowsCount

        val container = LinearLayout(context)
        container.orientation = LinearLayout.VERTICAL
        container.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val bg = GradientDrawable()
        bg.setColor(look.popup or (0xFF shl 24))
        bg.cornerRadius = 20 * density
        container.background = bg
        container.elevation = 10 * density

        val views = ArrayList<TextView>()
        var i = 0
        for (r in 0 until rowsCount) {
            val rowLayout = LinearLayout(context)
            rowLayout.orientation = LinearLayout.HORIZONTAL
            rowLayout.layoutDirection = View.LAYOUT_DIRECTION_LTR
            for (c in 0 until cols) {
                if (i >= labels.size) break
                val idx = i
                val tv = TextView(context)
                tv.text = labels[i]
                tv.gravity = Gravity.CENTER
                tv.setTextColor(look.onPopup)
                tv.maxLines = 1
                val iconRes = icons?.getOrNull(i) ?: 0
                if (iconRes != 0) {
                    // round-fill icon on top, short caption underneath
                    val d = try {
                        androidx.appcompat.content.res.AppCompatResources
                            .getDrawable(context, iconRes)?.mutate()
                    } catch (_: Exception) { null }
                    if (d != null) {
                        androidx.core.graphics.drawable.DrawableCompat
                            .setTint(d, look.onPopup)
                        val sz = (26 * density).toInt()
                        d.setBounds(0, 0, sz, sz)
                        tv.setCompoundDrawables(null, d, null, null)
                        tv.compoundDrawablePadding = (5 * density).toInt()
                        tv.setPadding(0, (12 * density).toInt(), 0, 0)
                    }
                    tv.textSize = 11.5f
                    tv.typeface = labelTypeface
                } else {
                    tv.textSize = if (cols == 1) 14f else 17f
                    tv.typeface = labelTypeface
                }
                tv.layoutParams =
                    LinearLayout.LayoutParams(gridCellW.toInt(), gridCellH.toInt())
                tv.setOnClickListener {
                    val h = gridHandler
                    dismissGridPopup()
                    h?.invoke(idx)
                }
                rowLayout.addView(tv)
                views.add(tv)
                i++
            }
            container.addView(rowLayout)
        }
        gridViews = views
        gridCount = labels.size
        gridIndex = if (initial in labels.indices) initial else -1
        highlightGrid()

        gridLeftInView = (width - totalW) / 2
        // a fourth row goes above: the entries people know keep their places
        val extra = if (icons != null) max(0, rowsCount - 3) * gridCellH else 0f
        gridTopInView = max(4 * density, height - (totalH - extra) - (keyHeightDp * density) * 2.2f) - extra

        val popup = PopupWindow(container, totalW.toInt(), totalH.toInt(), false)
        popup.isClippingEnabled = false
        popup.isTouchable = true
        val loc = IntArray(2)
        getLocationInWindow(loc)
        popup.showAtLocation(
            this, Gravity.NO_GRAVITY,
            (loc[0] + gridLeftInView).toInt(), (loc[1] + gridTopInView).toInt()
        )
        gridPopup = popup
        // dim the keyboard behind the menu so the focus falls on the menu
        menuDim = true
        invalidate()
    }

    /** The control page is up: its lesser-known keys explain themselves when
     *  held, and its faces are drawn smaller. */
    var helpMode = false
    private var helpPopup: PopupWindow? = null

    private fun showHelp(code: Int) {
        dismissPopups()
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        // as tall as the keys allow; it may reach over the strip, not further
        val room = height - paddingBottom + 36 * density
        val scene = ((room / density) - 118f).coerceIn(84f, 128f)
        val card = KeyHelp.card(context, look, code, scene) { dismissHelp() } ?: return
        val w = min(width - 24 * density, 340 * density).toInt()
        card.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val h = card.measuredHeight
        val popup = PopupWindow(card, w, h, false)
        popup.isClippingEnabled = false
        popup.isTouchable = true
        popup.animationStyle = android.R.style.Animation_Dialog
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val y = loc[1] + max(-36 * density, (height - paddingBottom - h) / 2f)
        popup.showAtLocation(this, Gravity.NO_GRAVITY, loc[0] + (width - w) / 2, y.toInt())
        helpPopup = popup
        menuDim = true
        invalidate()
    }

    /** Once: the control page introduces itself — hold a key to learn it. */
    fun showTour() {
        if (helpPopup != null || width == 0 || !isAttachedToWindow || !HoldTour.needed(context)) return
        val c = context
        val w = min(width - 12 * density, 420 * density).toInt()
        // over the strip as well: there is a board to show inside
        val h = (height - paddingBottom + 34 * density).toInt()
        val box = android.widget.LinearLayout(c)
        box.orientation = android.widget.LinearLayout.VERTICAL
        box.background = KbChrome.flat(look.popup or (0xFF shl 24), 22 * density, androidx.core.graphics.ColorUtils.setAlphaComponent(look.onPopup, 0x22), density.toInt())
        val q = (10 * density).toInt()
        box.setPadding(q, q, q, q)
        val tour = HoldTourView(c, look)
        tour.onFirstDone = { HoldTour.seen(c) }
        box.addView(tour, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        box.addView(android.widget.TextView(c).apply {
            setText(R.string.hold_ok)
            typeface = Fonts.bold(c); textSize = 14f; gravity = Gravity.CENTER
            setTextColor(look.onAccent)
            background = KbChrome.ripple(KbChrome.shape(Fill(look.accent or (0xFF shl 24)), 17 * density), look.onAccent, 17 * density)
            setOnClickListener { HoldTour.seen(c); dismissHelp() }
        }, android.widget.LinearLayout.LayoutParams(-1, (34 * density).toInt()).apply { topMargin = (8 * density).toInt() })
        val popup = PopupWindow(box, w, h, false)
        popup.isClippingEnabled = false
        popup.isTouchable = true
        popup.animationStyle = android.R.style.Animation_Dialog
        val loc = IntArray(2)
        getLocationInWindow(loc)
        popup.showAtLocation(this, Gravity.NO_GRAVITY, loc[0] + (width - w) / 2, (loc[1] - 34 * density).toInt())
        helpPopup = popup
        menuDim = true
        invalidate()
    }

    private fun dismissHelp() {
        val p = helpPopup ?: return
        helpPopup = null
        p.dismiss()
        menuDim = false
        invalidate()
    }

    /** True while a grid menu is open: the keys behind it are darkened. */
    private var menuDim = false

    private fun updateGridSelection(x: Float, y: Float) {
        if (gridCount == 0) return
        val col = ((x - gridLeftInView) / gridCellW).toInt()
        val row = ((y - gridTopInView) / gridCellH).toInt()
        if (x >= gridLeftInView && y >= gridTopInView && x < gridLeftInView + gridCellW * gridCols && col in 0 until gridCols && row >= 0) {
            val idx = row * gridCols + col
            // outside the item range keeps the current selection
            if (idx in 0 until gridCount) gridIndex = idx
        }
        highlightGrid()
    }

    private fun highlightGrid() {
        for ((i, tv) in gridViews.withIndex()) {
            val on = i == gridIndex
            // an inset background replaces the view's padding, which would
            // move the chosen icon up
            val pad = tv.paddingTop
            tv.background = if (!on) null else android.graphics.drawable.InsetDrawable(
                GradientDrawable().apply {
                    setColor(look.accent)
                    cornerRadius = 15 * density
                }, (4 * density).toInt())
            tv.setPadding(0, pad, 0, 0)
            val fg = if (on) look.onAccent else look.onPopup
            tv.setTextColor(fg)
            tv.compoundDrawables[1]?.let { androidx.core.graphics.drawable.DrawableCompat.setTint(it, fg) }
        }
    }

    private fun commitGridSelection() {
        val idx = gridIndex
        val h = gridHandler
        dismissGridPopup()
        if (idx >= 0) h?.invoke(idx)
    }

    private fun dismissGridPopup() {
        gridPopup?.dismiss()
        gridPopup = null
        gridViews = emptyList()
        gridCount = 0
        gridIndex = -1
        gridHandler = null
        if (menuDim) {
            menuDim = false
            invalidate()
        }
    }

    private fun updateAltSelection(x: Float, y: Float) {
        if (altChars.isEmpty()) return
        val rowsCount = (altChars.size + altCols - 1) / altCols
        val col = min(max(0, ((x - altPopupLeftInView) / altCellWidth).toInt()), altCols - 1)
        val row = min(max(0, ((y - altPopupTopInView) / altCellHeight).toInt()), rowsCount - 1)
        altIndex = min(row * altCols + col, altChars.size - 1)
        highlightAlt()
    }

    private fun highlightAlt() {
        for ((i, tv) in altViews.withIndex()) {
            val on = i == altIndex
            tv.background = if (!on) null else GradientDrawable().apply {
                setColor(look.accent)
                cornerRadius = popupRadius()
            }
            tv.setTextColor(if (on) look.onAccent else look.onPopup)
        }
    }

    private fun commitAltSelection() {
        val c = altChars.getOrNull(altIndex)
        dismissAltPopup()
        if (c != null) listener?.onChar(c)
    }

    // -------------------------------------------------------------- preview
    private fun popupRadius(): Float = (look.radiusDp + 4f).coerceIn(8f, 18f) * density

    /**
     * The enlarged letter over a pressed key.
     *
     * It used to be a window of its own, opened and closed for every letter;
     * a window costs several milliseconds each way, which is exactly the
     * time fast typing does not have. Now it is a drawing in the overlay of
     * the keyboard's own window ([previewHost]), so showing it costs one
     * redraw. Only where there is no room above the keys (the suggestion bar
     * is off) does the old window step in.
     */
    var previewHost: android.view.ViewGroup? = null

    private inner class PreviewDrawable : android.graphics.drawable.Drawable() {
        var label = ""
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val r = RectF()
        override fun draw(c: Canvas) {
            val rad = popupRadius()
            r.set(bounds)
            paint.color = (look.shadow and 0x00FFFFFF) or (0x50 shl 24)
            r.offset(0f, 1.5f * density)
            c.drawRoundRect(r, rad, rad, paint)
            r.set(bounds)
            paint.color = look.popup or (0xFF shl 24)
            c.drawRoundRect(r, rad, rad, paint)
            tp.typeface = labelTypeface
            tp.textSize = 30f * resources.displayMetrics.scaledDensity
            val m = tp.measureText(label)
            if (m > r.width() * 0.86f) tp.textSize *= r.width() * 0.86f / m
            tp.color = look.onPopup
            c.drawText(label, r.centerX(), r.centerY() - (tp.descent() + tp.ascent()) / 2, tp)
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private var previewDrawable: PreviewDrawable? = null
    private var previewOn: android.view.ViewGroup? = null

    private fun showPreview(key: PlacedKey) {
        dismissPreview()
        val w = max(key.rect.width(), 48 * density).toInt()
        val h = (key.rect.height() * 1.1f).toInt().coerceIn((44 * density).toInt(), (72 * density).toInt())
        val host = previewHost
        if (host != null && host.isAttachedToWindow) {
            val a = IntArray(2); val b = IntArray(2)
            getLocationInWindow(a); host.getLocationInWindow(b)
            val ox = a[0] - b[0]; val oy = a[1] - b[1]
            if (oy >= 34 * density || key.rect.top + oy - h >= 0) {
                val d = previewDrawable ?: PreviewDrawable().also { previewDrawable = it }
                d.label = key.displayLabel
                val left = (ox + key.rect.centerX() - w / 2f).toInt().coerceIn(0, max(0, host.width - w))
                val top = max(0, (oy + key.rect.top - h - 4 * density).toInt())
                d.setBounds(left, top, left + w, top + h)
                host.overlay.add(d)
                d.invalidateSelf()
                previewOn = host
                return
            }
        }
        val tv = TextView(context)
        tv.text = key.displayLabel
        tv.gravity = Gravity.CENTER
        tv.setTextColor(look.onPopup)
        tv.textSize = 30f
        tv.typeface = labelTypeface
        val bg = GradientDrawable()
        bg.setColor(look.popup or (0xFF shl 24))
        bg.cornerRadius = popupRadius()
        tv.background = bg
        val popup = PopupWindow(tv, w, h, false)
        popup.isClippingEnabled = false
        popup.isTouchable = false
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val x = loc[0] + key.rect.centerX() - w / 2f
        val y = loc[1] + key.rect.top - h - 6 * density
        popup.showAtLocation(this, Gravity.NO_GRAVITY, x.toInt(), y.toInt())
        previewPopup = popup
    }

    /** The finger whose letter the preview shows. */
    private var previewPointerId = -1

    private fun dismissPreview() {
        previewPointerId = -1
        previewOn?.let { h -> previewDrawable?.let { h.overlay.remove(it) } }
        previewOn = null
        previewPopup?.dismiss()
        previewPopup = null
    }

    private fun dismissAltPopup() {
        altPopup?.dismiss()
        altPopup = null
        altViews = emptyList()
        altChars = emptyList()
    }

    fun dismissPopups() {
        dismissPreview()
        dismissAltPopup()
        dismissGridPopup()
        dismissHelp()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        dismissPopups()
        super.onDetachedFromWindow()
    }
}
