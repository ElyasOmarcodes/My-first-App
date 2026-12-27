package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * What the lesser-known keys of the control page do, shown rather than told:
 * holding such a key opens a card in which that key is pressed, over and
 * over, on a small line of text.
 */
object KeyHelp {

    /** One moment of a demonstration: which of the drawn keys goes down
     *  (-1: none), and what the text looks like afterwards. */
    class Step(val press: Int, val text: String, val caret: Int, val anchor: Int = caret,
               /** which field has the caret (Tab) */
               val field: Int = 0,
               /** what lies on the clipboard, if anything */
               val clip: String? = null,
               /** a small window is open over the text (Esc) */
               val window: Boolean = false,
               val ms: Int = 900)

    class Demo(val title: Int, val text: Int, val keys: List<Int>, val steps: List<Step>, val fields: Int = 1,
               /** the first key stays on once pressed (Select) */
               val holds: Boolean = false)

    private val KEYS = setOf(Keys.TAB, Keys.ESC, Keys.HOME, Keys.END, Keys.SHIFT, Keys.SELECT_ALL,
        Keys.COPY, Keys.CUT, Keys.PASTE, Keys.UNDO, Keys.REDO)

    fun has(code: Int) = code in KEYS

    fun homeIcon(rtl: Boolean) = if (rtl) R.drawable.ic_key_end else R.drawable.ic_key_home
    fun endIcon(rtl: Boolean) = if (rtl) R.drawable.ic_key_home else R.drawable.ic_key_end

    fun demo(c: Context, code: Int): Demo? {
        val s = c.getString(R.string.demo_text)
        val all = s.length
        val cut = s.lastIndexOf(' ')          // before the last word
        val less = s.substring(0, cut)
        val word = s.substring(cut + 1)
        val mid = s.indexOf(' ', s.indexOf(' ') + 1)
        val rtl = s[0].code > 0x590
        val on = if (rtl) R.drawable.ic_key_arrow_left else R.drawable.ic_key_arrow_right
        return when (code) {
            Keys.HOME -> Demo(R.string.help_home, R.string.help_home_text, listOf(homeIcon(rtl)), listOf(
                Step(-1, s, all), Step(0, s, 0, ms = 1700)))
            Keys.END -> Demo(R.string.help_end, R.string.help_end_text, listOf(endIcon(rtl)), listOf(
                Step(-1, s, 0), Step(0, s, all, ms = 1700)))
            Keys.TAB -> Demo(R.string.help_tab, R.string.help_tab_text, listOf(R.drawable.ic_key_tab), listOf(
                Step(-1, less, cut), Step(0, less, 0, field = 1, ms = 1700)), fields = 2)
            Keys.ESC -> Demo(R.string.help_esc, R.string.help_esc_text, listOf(0), listOf(
                Step(-1, s, all, window = true, ms = 1200), Step(0, s, all, ms = 1700)))
            Keys.SHIFT -> Demo(R.string.help_select, R.string.help_select_text, listOf(R.drawable.ic_key_select, on),
                listOf(Step(-1, s, mid), Step(0, s, mid, ms = 700)) +
                    (1..min(5, all - mid)).map { Step(1, s, mid + it, mid, ms = if (it == min(5, all - mid)) 1700 else 380) }, holds = true)
            Keys.SELECT_ALL -> Demo(R.string.help_all, R.string.help_all_text, listOf(R.drawable.ic_key_select_all), listOf(
                Step(-1, s, all), Step(0, s, all, 0, ms = 1700)))
            Keys.COPY -> Demo(R.string.help_copy, R.string.help_copy_text, listOf(R.drawable.ic_key_copy), listOf(
                Step(-1, s, all, cut + 1), Step(0, s, all, cut + 1, clip = word, ms = 1900)))
            Keys.CUT -> Demo(R.string.help_cut, R.string.help_cut_text, listOf(R.drawable.ic_key_cut), listOf(
                Step(-1, s, all, cut + 1), Step(0, less, cut, clip = word, ms = 1900)))
            Keys.PASTE -> Demo(R.string.help_paste, R.string.help_paste_text, listOf(R.drawable.ic_key_paste), listOf(
                Step(-1, "$less ", cut + 1, clip = word), Step(0, s, all, clip = word, ms = 1900)))
            Keys.UNDO -> Demo(R.string.help_undo, R.string.help_undo_text,
                listOf(R.drawable.ic_key_backspace, R.drawable.ic_key_undo), listOf(
                Step(-1, s, all), Step(0, less, cut, ms = 1100), Step(1, s, all, ms = 1700)))
            Keys.REDO -> Demo(R.string.help_redo, R.string.help_redo_text,
                listOf(R.drawable.ic_key_undo, R.drawable.ic_key_redo), listOf(
                Step(-1, s, all), Step(0, less, cut, ms = 1100), Step(1, s, all, ms = 1700)))
            else -> null
        }
    }

    /** The whole card: name of the key, the moving picture, one sentence. */
    fun card(c: Context, look: KbLook, code: Int, sceneDp: Float, close: () -> Unit): View? {
        val demo = demo(c, code) ?: return null
        fun dp(v: Float) = KbChrome.dp(c, v)
        val fg = look.onPopup
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        box.background = KbChrome.flat(look.popup or (0xFF shl 24), dp(22f).toFloat(),
            ColorUtils.setAlphaComponent(fg, 0x22), dp(1f))
        box.setPadding(dp(14f), dp(10f), dp(14f), dp(14f))

        val head = LinearLayout(c)
        head.gravity = Gravity.CENTER_VERTICAL
        head.layoutDirection = c.resources.configuration.layoutDirection
        head.addView(TextView(c).apply {
            setText(demo.title)
            typeface = Fonts.get(c); setTypeface(typeface, android.graphics.Typeface.BOLD)
            textSize = 15.5f; setTextColor(fg); maxLines = 1
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(ImageView(c).apply {
            setImageDrawable(CloseMark(ColorUtils.setAlphaComponent(fg, 0xB0), dp(2f).toFloat()))
            val q = dp(11f); setPadding(q, q, q, q)
            background = KbChrome.ripple(null, fg, dp(18f).toFloat())
            contentDescription = c.getString(R.string.help_close)
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(dp(36f), dp(36f)))
        box.addView(head)
        box.addView(DemoView(c, look, demo), LinearLayout.LayoutParams(-1, dp(sceneDp)).apply { topMargin = dp(4f) })
        box.addView(TextView(c).apply {
            setText(demo.text)
            typeface = Fonts.get(c); textSize = 13.5f
            setTextColor(ColorUtils.setAlphaComponent(fg, 0xDD))
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.1f)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })
        box.setOnClickListener { close() }
        return box
    }

    private class CloseMark(private val color: Int, private val w: Float) : android.graphics.drawable.Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = w; strokeCap = Paint.Cap.ROUND; color = this@CloseMark.color }
        override fun draw(cv: Canvas) {
            val b = bounds
            cv.drawLine(b.left + w, b.top + w, b.right - w, b.bottom - w, p)
            cv.drawLine(b.right - w, b.top + w, b.left + w, b.bottom - w, p)
        }
        override fun getIntrinsicWidth() = 100
        override fun getIntrinsicHeight() = 100
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /**
     * Plays a [Demo] in a loop. Every step has the same rhythm: the finger
     * comes down on a key, the key gives way, and the text glides into its
     * new state. Everything is computed from the time alone, so a picture of
     * any moment can be taken and a dropped frame costs nothing.
     */
    @SuppressLint("ViewConstructor")
    class DemoView(c: Context, private val look: KbLook, private val demo: Demo) : View(c) {
        private val d = resources.displayMetrics.density
        private val began = SystemClock.uptimeMillis()
        private val total = demo.steps.sumOf { it.ms }
        /** Set in tests: the moment to show instead of the clock's. */
        var at: Long = -1

        private val fg = look.onPopup
        private val ground = ColorUtils.blendARGB(look.popup or (0xFF shl 24), fg, 0.07f)
        private val paper = ColorUtils.blendARGB(look.popup or (0xFF shl 24), if (look.dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(), 0.45f)
        private val accent = readable(look.accent, paper)
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Fonts.get(context); textSize = 16f * resources.displayMetrics.scaledDensity
        }
        private val small = TextPaint(tp).apply { textSize = 12f * resources.displayMetrics.scaledDensity }
        private val r = RectF()
        private val layouts = HashMap<String, StaticLayout>()

        private fun readable(col: Int, bg: Int): Int {
            var t = 0f
            while (t < 1f) {
                val x = ColorUtils.blendARGB(col, fg, t) or (0xFF shl 24)
                if (ColorUtils.calculateContrast(x, bg) >= 3.0) return x
                t += 0.1f
            }
            return fg
        }

        private fun layout(s: String, w: Int): StaticLayout = layouts.getOrPut("$w|$s") {
            tp.color = fg
            StaticLayout.Builder.obtain(s, 0, s.length, tp, w)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setMaxLines(1).build()
        }

        private fun ease(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }
        private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

        override fun onDraw(cv: Canvas) {
            val clock = if (at >= 0) at else SystemClock.uptimeMillis() - began
            var t = (clock % total).toInt()
            var i = 0
            while (t >= demo.steps[i].ms) { t -= demo.steps[i].ms; i++ }
            val now = demo.steps[i]
            // the loop starts afresh: no gliding back from the last picture
            val was = if (i == 0) now else demo.steps[i - 1]
            val quick = now.ms < 500
            val go = ease((t - (if (quick) 60 else 170)) / (if (quick) 150f else 330f))
            val open = if (i == 0) ease(t / 260f) else 1f

            val w = width.toFloat(); val h = height.toFloat()
            r.set(0f, 0f, w, h)
            p.color = ground
            cv.drawRoundRect(r, 16 * d, 16 * d, p)

            // ---- the keys, below
            val kh = min(38 * d, h * 0.32f)
            val top = h - kh - 9 * d
            val kw = 50 * d
            val n = demo.keys.size
            for (k in 0 until n) {
                val left = w / 2 + (k - n / 2f) * (kw + 12 * d) + 6 * d
                drawKey(cv, k, left, top, kw, kh, if (now.press == k) t else -1, if (quick) 200 else 420,
                    demo.holds && k == 0 && (i > 1 || i == 1 && go > 0f))
            }

            // ---- the text field(s), above
            val room = top - 9 * d
            val count = demo.fields
            val gap = 7 * d
            val fh = min(40 * d, (room - 9 * d - (count - 1) * gap) / count)
            val y0 = 9 * d + (room - 9 * d - count * fh - (count - 1) * gap) / 2
            val clip = demo.steps.any { it.clip != null }
            val fr = w - 14 * d - (if (clip) 74 * d else 0f)
            for (f in 0 until count) {
                val y = y0 + f * (fh + gap)
                r.set(14 * d, y, fr, y + fh)
                val lit = mix(if (was.field == f) 1f else 0f, if (now.field == f) 1f else 0f, go)
                p.color = paper
                cv.drawRoundRect(r, 10 * d, 10 * d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = (1 + 0.8f * lit) * d
                p.color = ColorUtils.blendARGB(ColorUtils.blendARGB(paper, fg, 0.18f), accent, lit)
                cv.drawRoundRect(r, 10 * d, 10 * d, p)
                p.style = Paint.Style.FILL
                field(cv, f, was, now, go, open, t)
            }
            if (clip) board(cv, was, now, go, fr + 8 * d, y0, 66 * d, fh)
            if (now.window || was.window) window(cv, if (now.window) open else 1 - go, w, y0, fh)
            if (at < 0) postInvalidateOnAnimation()
        }

        private fun field(cv: Canvas, f: Int, was: Step, now: Step, go: Float, open: Float, t: Int) {
            val inner = (r.width() - 22 * d).toInt()
            val x0 = r.left + 11 * d
            // the second field is still empty
            val a = layout(if (f == 0) was.text else "", inner)
            val b = layout(if (f == 0) now.text else "", inner)
            val rtl = context.getString(R.string.demo_text)[0].code > 0x590
            val ty = r.centerY() - layout(context.getString(R.string.demo_text), inner).height / 2f
            fun x(l: StaticLayout, s: String, o: Int) =
                x0 + if (s.isEmpty()) (if (rtl) inner.toFloat() else 0f) else l.getPrimaryHorizontal(o.coerceIn(0, s.length))
            cv.save()
            cv.clipRect(r)
            // two steps with a caret in different fields do not share a path
            val here = now.field == f
            val same = was.field == now.field
            val end = if (!here) 0f else {
                val to = if (f == 0) x(b, now.text, now.caret) else x(b, "", 0)
                if (same && f == 0) mix(x(a, was.text, was.caret), to, go) else to
            }
            if (here && f == 0) {
                val fromA = x(a, was.text, was.anchor); val toA = x(b, now.text, now.anchor)
                val anchor = mix(fromA, toA, go)
                val on = mix(if (was.anchor != was.caret) 1f else 0f, if (now.anchor != now.caret) 1f else 0f, go)
                if (on > 0.01f) {
                    p.color = ColorUtils.setAlphaComponent(accent, (0x60 * on * open).toInt())
                    cv.drawRoundRect(min(anchor, end), r.top + 6 * d, max(anchor, end), r.bottom - 6 * d, 3 * d, 3 * d, p)
                }
            }
            if (f == 0) {
                fun text(l: StaticLayout, alpha: Float) {
                    if (alpha <= 0.01f) return
                    tp.color = ColorUtils.setAlphaComponent(fg, (255 * alpha).toInt())
                    cv.save(); cv.translate(x0, ty); l.draw(cv); cv.restore()
                }
                if (was.text == now.text) text(b, open) else { text(a, 1 - go); text(b, go) }
            }
            val moving = go > 0f && go < 1f
            val blink = moving || (t / 480) % 2 == 0
            if (here && blink && (same || go > 0.5f) || !here && was.field == f && go < 0.5f) {
                p.color = accent
                val cx = if (here) end else x(b, now.text, was.caret)
                cv.drawRoundRect(cx - d, r.top + min(8 * d, r.height() * 0.2f), cx + d, r.bottom - min(8 * d, r.height() * 0.2f), d, d, p)
            }
            cv.restore()
        }

        /** The clipboard beside the field: the word flies in or out. */
        private fun board(cv: Canvas, was: Step, now: Step, go: Float, x: Float, y: Float, w: Float, h: Float) {
            p.color = ColorUtils.setAlphaComponent(accent, 0x2E)
            cv.drawRoundRect(x, y, x + w, y + h, 10 * d, 10 * d, p)
            val word = now.clip ?: was.clip
            val full = if (was.clip != null) 1f else if (now.clip != null) go else 0f
            KbChrome.icon(context, R.drawable.ic_key_clipboard, ColorUtils.setAlphaComponent(accent, (255 * (1 - full)).toInt()), 0)?.let {
                val s = (20 * d).toInt(); val l = (x + (w - s) / 2).toInt(); val tt = (y + (h - s) / 2).toInt()
                if (full < 1f) { it.setBounds(l, tt, l + s, tt + s); it.draw(cv) }
            }
            if (word == null) return
            small.color = ColorUtils.setAlphaComponent(fg, (255 * full).toInt())
            small.textAlign = Paint.Align.CENTER
            val base = y + h / 2 - (small.descent() + small.ascent()) / 2
            cv.drawText(word, x + w / 2 - (1 - full) * 46 * d, base, small)
            // pasting: a copy of the word travels to the text
            if (now.press >= 0 && was.clip != null && go > 0f && go < 1f) {
                small.color = ColorUtils.setAlphaComponent(accent, (255 * sin(PI * go)).toInt())
                cv.drawText(word, x + w / 2 - go * 90 * d, base - (sin(PI * go) * 8 * d).toFloat(), small)
            }
        }

        /** A little open window, for Esc to close. */
        private fun window(cv: Canvas, on: Float, w: Float, y: Float, h: Float) {
            if (on <= 0.01f) return
            val ww = w * 0.46f * mix(0.86f, 1f, on); val hh = (h + 14 * d) * mix(0.86f, 1f, on)
            val cy = y + h / 2
            r.set(w / 2 - ww / 2, cy - hh / 2, w / 2 + ww / 2, cy + hh / 2)
            val a = (255 * on).toInt()
            p.color = ColorUtils.setAlphaComponent(0xFF000000.toInt(), (0x38 * on).toInt())
            cv.drawRoundRect(r.left, r.top + 2 * d, r.right, r.bottom + 2 * d, 11 * d, 11 * d, p)
            p.color = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(paper, accent, 0.16f), a)
            cv.drawRoundRect(r, 11 * d, 11 * d, p)
            p.color = ColorUtils.setAlphaComponent(fg, (a * 0.45f).toInt())
            for ((k, len) in listOf(0.62f, 0.40f).withIndex()) {
                val ly = r.top + (11 + k * 9) * d
                cv.drawRoundRect(r.centerX() - ww * len / 2, ly, r.centerX() + ww * len / 2, ly + 3.5f * d, 2 * d, 2 * d, p)
            }
            p.color = ColorUtils.setAlphaComponent(accent, a)
            cv.drawRoundRect(r.centerX() - 15 * d, r.bottom - 15 * d, r.centerX() + 15 * d, r.bottom - 7 * d, 4 * d, 4 * d, p)
        }

        private fun drawKey(cv: Canvas, k: Int, x: Float, y: Float, w: Float, h: Float, t: Int, len: Int, on: Boolean) {
            // down quickly, up softly
            val down = if (t < 0 || t > len) 0f else if (t < len / 4) ease(t / (len / 4f)) else 1 - ease((t - len / 4f) / (len * 0.75f))
            val s = 1 - 0.09f * down
            r.set(x + w * (1 - s) / 2, y + h * (1 - s) / 2, x + w - w * (1 - s) / 2, y + h - h * (1 - s) / 2)
            val rad = min(look.radiusDp + 3f, 11f) * d
            // a key that is on is drawn inverted, as on the keyboard
            val ink = (if (on) look.fn.mean else look.fnText) or (0xFF shl 24)
            val face = if (on) look.fnText or (0xFF shl 24) else ColorUtils.blendARGB(look.fn.mean or (0xFF shl 24), look.pressed(look.fn, look.fnText) or (0xFF shl 24), down)
            p.color = ColorUtils.setAlphaComponent(0xFF000000.toInt(), 0x30)
            cv.drawRoundRect(r.left, r.top + 1.5f * d, r.right, r.bottom + 1.5f * d, rad, rad, p)
            p.color = face
            cv.drawRoundRect(r, rad, rad, p)
            val icon = demo.keys[k]
            if (icon != 0) KbChrome.icon(context, icon, ink)?.let {
                val q = (min(20 * d, h * 0.6f) * s).toInt()
                val l = (r.centerX() - q / 2f).toInt(); val tt = (r.centerY() - q / 2f).toInt()
                it.setBounds(l, tt, l + q, tt + q); it.draw(cv)
            } else {
                small.color = ink; small.textAlign = Paint.Align.CENTER
                cv.drawText("Esc", r.centerX(), r.centerY() - (small.descent() + small.ascent()) / 2, small)
            }
            // the finger
            if (t in 0..len) {
                val g = t / len.toFloat()
                p.color = ColorUtils.setAlphaComponent(accent, (0x78 * (1 - g)).toInt())
                cv.drawCircle(r.centerX(), r.centerY(), mix(8f, 25f, ease(g)) * d, p)
            }
        }
    }
}
