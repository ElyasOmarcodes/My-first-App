package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import kotlin.math.min

/** A tiny keyboard in a theme's colours, for the gallery. */
@SuppressLint("ViewConstructor")
class MiniBoard(c: Context, look: KbLook) : View(c) {
    var look: KbLook = look
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        setMeasuredDimension(w, (w * 0.60f).toInt())
    }

    override fun onDraw(cv: Canvas) {
        val lk = look
        val d = resources.displayMetrics.density
        val w = width.toFloat(); val h = height.toFloat()
        p.color = lk.bg or (0xFF shl 24)
        cv.drawRect(0f, 0f, w, h, p)
        val pad = w * 0.045f
        val gap = w * (0.014f + 0.0035f * min(lk.gapDp, 6f))
        val cols = 8
        val rows = 4
        val kw = (w - 2 * pad - (cols - 1) * gap) / cols
        val kh = (h - 2 * pad - (rows - 1) * gap) / rows
        val rad = min(kh / 2, lk.radiusDp / 24f * kh * 0.62f + 1f)
        fun key(x: Float, y: Float, kww: Float, f: Fill, label: Int, mark: Boolean) {
            r.set(x, y, x + kww, y + kh)
            if (lk.shadowDp > 0f) {
                p.color = lk.shadow
                cv.drawRoundRect(r.left, r.top + d, r.right, r.bottom + d, rad, rad, p)
            }
            val s = KbChrome.shape(f, rad)
            s.setBounds(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt())
            s.draw(cv)
            if (lk.strokeDp > 0f) {
                p.style = Paint.Style.STROKE; p.strokeWidth = min(lk.strokeDp, 2f) * d * 0.7f; p.color = lk.stroke
                cv.drawRoundRect(r, rad, rad, p)
                p.style = Paint.Style.FILL
            }
            if (mark) {
                p.color = label
                val m = min(kww, kh) * 0.13f
                cv.drawRoundRect(r.centerX() - m * 1.5f, r.centerY() - m * 0.55f, r.centerX() + m * 1.5f, r.centerY() + m * 0.55f, m, m, p)
            }
        }
        for (row in 0 until 3) {
            val y = pad + row * (kh + gap)
            for (i in 0 until cols) {
                val edge = row == 2 && (i == 0 || i == cols - 1)
                key(pad + i * (kw + gap), y, kw, if (edge) lk.fn else lk.key, if (edge) lk.fnText else lk.text, true)
            }
        }
        val y = pad + 3 * (kh + gap)
        val side = kw * 1.5f + gap * 0.5f
        key(pad, y, side, lk.fn, lk.fnText, true)
        key(pad + side + gap, y, w - 2 * pad - 2 * side - 2 * gap, lk.space, lk.spaceText, false)
        key(w - pad - side, y, side, lk.action, lk.actionText, true)
    }
}

/**
 * Colour swatches in as many columns as fit. The chosen one carries a ring
 * and a tick; the first cell can be the rainbow that opens the full picker.
 */
@SuppressLint("ViewConstructor")
class SwatchGrid(
    c: Context, private val colors: IntArray, private val cellDp: Float,
    private val custom: Boolean, private val round: Boolean,
    private val onCustom: () -> Unit = {}, private val onPick: (Int) -> Unit
) : View(c) {

    /** Marked if it is one of [colors]; else the rainbow cell shows it. */
    var chosen: Int? = null
        set(v) { field = v; invalidate() }
    var labels: List<String>? = null

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Ui.attr(c, com.google.android.material.R.attr.colorOnSurface)
    private val edge = Ui.attr(c, R.attr.hkCardStroke)
    private val r = RectF()
    private var cols = 1
    private var cell = 1f
    private val count get() = colors.size + if (custom) 1 else 0
    private val tick = Path()

    private fun columns(w: Int): Int {
        val fit = (w / (cellDp * d)).toInt().coerceAtLeast(1)
        // few enough for even rows: no lone swatch on a last line
        if (count <= fit) return count
        if (count in 11..12) return if (fit >= count) count else 6.coerceAtMost(fit)
        return fit
    }

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws)
        cols = columns(w)
        cell = min(w / cols.toFloat(), cellDp * d * 1.35f)
        val rows = (count + cols - 1) / cols
        setMeasuredDimension(w, (rows * cell).toInt())
    }

    private fun left() = (width - cols * cell) / 2

    private fun colOf(i: Int) = (i % cols).let { if (layoutDirection == LAYOUT_DIRECTION_RTL) cols - 1 - it else it }

    override fun onDraw(cv: Canvas) {
        val lead = if (custom) 1 else 0
        val known = chosen != null && colors.any { same(it, chosen!!) }
        for (i in 0 until count) {
            val x = left() + colOf(i) * cell
            val y = (i / cols) * cell
            val m = cell * 0.13f
            r.set(x + m, y + m, x + cell - m, y + cell - m)
            val rad = if (round) r.width() / 2 else r.width() * 0.30f
            val on: Boolean
            val col: Int
            if (i < lead) {
                on = chosen != null && !known
                p.shader = SweepGradient(r.centerX(), r.centerY(), RAINBOW, null)
                cv.drawRoundRect(r, rad, rad, p)
                p.shader = null
                // the colour in use sits in the middle once it is a custom one
                val inner = r.width() * if (on) 0.30f else 0.24f
                p.color = if (on) chosen!! or (0xFF shl 24) else Color.WHITE
                cv.drawCircle(r.centerX(), r.centerY(), inner, p)
                if (!on) {
                    p.color = 0xFF33333A.toInt()
                    p.strokeWidth = 2f * d; p.strokeCap = Paint.Cap.ROUND
                    val k = r.width() * 0.11f
                    cv.drawLine(r.centerX() - k, r.centerY(), r.centerX() + k, r.centerY(), p)
                    cv.drawLine(r.centerX(), r.centerY() - k, r.centerX(), r.centerY() + k, p)
                }
                col = if (on) chosen!! else Color.WHITE
            } else {
                col = colors[i - lead]
                on = known && same(col, chosen!!)
                p.color = col or (0xFF shl 24)
                cv.drawRoundRect(r, rad, rad, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = edge
                cv.drawRoundRect(r, rad, rad, p)
                p.style = Paint.Style.FILL
            }
            if (on) {
                val g = 3.2f * d
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * d; p.color = ring
                cv.drawRoundRect(r.left - g, r.top - g, r.right + g, r.bottom + g, rad + g, rad + g, p)
                p.strokeWidth = 2.6f * d; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
                p.color = KbLook.on(col)
                val s = r.width() * 0.17f
                tick.rewind()
                tick.moveTo(r.centerX() - s, r.centerY() + s * 0.05f)
                tick.lineTo(r.centerX() - s * 0.25f, r.centerY() + s * 0.75f)
                tick.lineTo(r.centerX() + s * 1.05f, r.centerY() - s * 0.7f)
                cv.drawPath(tick, p)
                p.style = Paint.Style.FILL
            }
        }
    }

    private fun same(a: Int, b: Int) = (a and 0xFFFFFF) == (b and 0xFFFFFF)

    private fun at(e: MotionEvent): Int {
        val c = ((e.x - left()) / cell).toInt()
        val row = (e.y / cell).toInt()
        if (e.x < left() || c !in 0 until cols || row < 0) return -1
        val i = row * cols + if (layoutDirection == LAYOUT_DIRECTION_RTL) cols - 1 - c else c
        return if (i < count) i else -1
    }

    private var down = -1

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = at(e); return down >= 0 }
            MotionEvent.ACTION_UP -> {
                val i = at(e)
                if (i >= 0 && i == down) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    performClick()
                    if (custom && i == 0) onCustom()
                    else onPick(colors[i - if (custom) 1 else 0])
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    companion object {
        /**
         * Eight columns, grouped by row: neutrals, then blues, greens,
         * warms and pinks, so related colours sit together instead of the
         * grid reading as a jumble.
         */
        val PALETTE = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFFE7EAF2.toInt(), 0xFFB9C1D4.toInt(), 0xFF8691AC.toInt(),
            0xFF5A6480.toInt(), 0xFF2B3346.toInt(), 0xFF141B2D.toInt(), 0xFF000000.toInt(),

            0xFF6C7BFF.toInt(), 0xFF4FA3FF.toInt(), 0xFF38BDF8.toInt(), 0xFF33D6E8.toInt(),
            0xFF1A73E8.toInt(), 0xFF3F51B5.toInt(), 0xFF5E35B1.toInt(), 0xFFA972FF.toInt(),

            0xFF2DD4A7.toInt(), 0xFF34D399.toInt(), 0xFF66BB6A.toInt(), 0xFF9BE564.toInt(),
            0xFF26A69A.toInt(), 0xFF009688.toInt(), 0xFF0E7C66.toInt(), 0xFF14532D.toInt(),

            0xFFFFCA28.toInt(), 0xFFFFB03A.toInt(), 0xFFFF8A4C.toInt(), 0xFFFF7043.toInt(),
            0xFFEF5350.toInt(), 0xFFD32F2F.toInt(), 0xFF8D6E63.toInt(), 0xFF5D4037.toInt(),

            0xFFFF6B8A.toInt(), 0xFFFF5CA8.toInt(), 0xFFEC407A.toInt(), 0xFFAB47BC.toInt(),
            0xFF7E57C2.toInt(), 0xFF78909C.toInt(), 0xFF37474F.toInt(), 0xFF263238.toInt()
        )

        private val RAINBOW = intArrayOf(0xFFFF5A5F.toInt(), 0xFFFFB400.toInt(), 0xFF7BD34B.toInt(), 0xFF16C2B0.toInt(),
            0xFF2F80FF.toInt(), 0xFF8A4DFF.toInt(), 0xFFFF4FA0.toInt(), 0xFFFF5A5F.toInt())
    }
}

/**
 * The studio's stage: the real keyboard, strip and all, laid out at full
 * width and shown to scale. Touching a part of it selects that part.
 */
@SuppressLint("ViewConstructor")
class KeyboardStage(c: Context, private val onPart: (String) -> Unit) : ViewGroup(c) {
    private val board = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private val strip = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; layoutDirection = LAYOUT_DIRECTION_RTL }
    private val words = ArrayList<TextView>()
    private val kv = KeyboardView(c)
    private var scale = 1f
    /** The most height the picture may take. */
    var maxHeight = KbChrome.dp(c, 260f)

    init {
        for (w in listOf("ستاسو", "کیبورډ", "ښکلی")) {
            val t = TextView(c)
            t.text = w
            t.gravity = Gravity.CENTER
            t.maxLines = 1
            words.add(t)
            strip.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        board.addView(strip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, KbChrome.dp(c, 40f)))
        board.addView(kv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(board)
        clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) =
                o.setRoundRect(0, 0, v.width, v.height, KbChrome.dp(c, 20f).toFloat())
        }
        contentDescription = c.getString(R.string.studio_stage_hint)
    }

    fun show(p: SharedPreferences, look: KbLook) {
        kv.look = look
        kv.keyHeightDp = p.getInt("key_height", 72)
        kv.arrowRowScale = p.getInt("arrow_height", 69) / 100f
        val rows = ArrayList<List<KeyDef>>(Layouts.PASHTO.rows)
        rows.add(listOf(
            KeyDef("۱۲۳", code = Keys.SYM, width = 1.5f, hintIcon = Keys.ICON_MIC),
            Layouts.PASHTO.extraKey,
            KeyDef("پښتو", code = Keys.SPACE, width = 4f),
            KeyDef("."),
            KeyDef("↵", code = Keys.ENTER, width = 1.5f)))
        if (p.getBoolean("arrows", false)) rows.add(listOf(
            KeyDef("▲", code = Keys.ARROW_UP), KeyDef("▼", code = Keys.ARROW_DOWN),
            KeyDef("◀", code = Keys.ARROW_LEFT), KeyDef("▶", code = Keys.ARROW_RIGHT)))
        kv.setKeyboard(rows, rows.map { r -> r.map { it.label } })
        board.setBackgroundColor(look.bg or (0xFF shl 24))
        val size = p.getInt("sugg_font", 17).toFloat()
        words.forEachIndexed { i, t ->
            t.textSize = size
            t.typeface = Fonts.get(context)
            t.setTextColor(if (i == 1) look.accent else look.text)
        }
        requestLayout()
    }

    override fun onMeasure(ws: Int, hs: Int) {
        val room = MeasureSpec.getSize(ws)
        val full = min(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        board.measure(MeasureSpec.makeMeasureSpec(full, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val top = if (MeasureSpec.getMode(hs) == MeasureSpec.UNSPECIFIED) maxHeight else min(maxHeight, MeasureSpec.getSize(hs))
        scale = min(1f, min(room / board.measuredWidth.toFloat(), top / board.measuredHeight.toFloat()))
        setMeasuredDimension((board.measuredWidth * scale).toInt(), (board.measuredHeight * scale).toInt())
    }

    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        board.layout(0, 0, board.measuredWidth, board.measuredHeight)
        board.pivotX = 0f; board.pivotY = 0f
        board.scaleX = scale; board.scaleY = scale
        invalidateOutline()
    }

    override fun onInterceptTouchEvent(e: MotionEvent) = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val x = e.x / scale; val y = e.y / scale
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onPart(if (y < strip.height) "strip" else when (kv.roleAt(x, y - strip.height)) {
                Keys.ROLE_LETTER -> "col_key"
                Keys.ROLE_FUNCTION -> "col_special"
                Keys.ROLE_ACTION -> "col_enter"
                else -> "col_bg"
            })
        }
        return true
    }
}
