package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import androidx.preference.PreferenceManager
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * "Not sure what a key does? Hold it." Told without words: a question mark
 * hangs over a key of the control page, a hand comes and holds that key while
 * a ring closes around it, and the key's own explanation opens.
 *
 * Everyone sees it once: in the introduction, or, after an update, as a page
 * of its own when the app opens or as a card when the control page does.
 */
object HoldTour {
    private const val PREF_SEEN = "hold_tour_seen"

    fun needed(c: Context): Boolean = !PreferenceManager.getDefaultSharedPreferences(c).getBoolean(PREF_SEEN, false)

    fun seen(c: Context) = PreferenceManager.getDefaultSharedPreferences(c).edit().putBoolean(PREF_SEEN, true).apply()
}

/** The moving picture. Like [KeyHelp.DemoView] it is a function of the time
 *  alone, so any moment of it can be drawn and a lost frame costs nothing. */
@SuppressLint("ViewConstructor")
class HoldTourView(c: Context, private val look: KbLook) : View(c) {
    private val d = resources.displayMetrics.density
    private var began = 0L
    /** Set in tests: the moment to show instead of the clock's. */
    var at: Long = -1
    /** Called once, when the first key has been explained. */
    var onFirstDone: (() -> Unit)? = null

    private class Key(val def: KeyDef, val row: Int, val x: Float, val w: Float)
    private class Scene(val key: Int, val demo: KeyHelp.Demo, val view: KeyHelp.DemoView) {
        val play = demo.steps.sumOf { it.ms }
        val length get() = OPEN + play + CLOSE
    }

    private companion object {
        /** when, within a scene: the mark is up, the hand arrives, holds, the card is open */
        const val HAND = 750
        const val DOWN = 1500
        const val HELD = 2350
        const val OPEN = 2700
        const val CLOSE = 650
        /** the hand of a pointing finger, tip at (11.5, 6), on a 24-unit grid */
        const val HANDPATH = "M18.84,15.87l-4.54,-2.26c-0.17,-0.07 -0.35,-0.11 -0.54,-0.11H13v-6C13,6.67 12.33,6 11.5,6S10,6.67 10,7.5v10.74l-3.43,-0.72c-0.08,-0.01 -0.15,-0.03 -0.24,-0.03c-0.31,0 -0.59,0.13 -0.79,0.33l-0.79,0.8l4.94,4.94C9.96,23.83 10.34,24 10.75,24h6.79c0.75,0 1.33,-0.55 1.44,-1.28l0.75,-5.27c0.01,-0.07 0.02,-0.14 0.02,-0.2C19.75,16.63 19.37,16.09 18.84,15.87z"
    }

    private val rows: List<List<KeyDef>> = Layouts.editPanel(c, c.getString(R.string.demo_text)[0].code > 0x590) + listOf(listOf(
        KeyDef("", code = Keys.ABC, width = 1.7f, icon = R.drawable.ic_key_control),
        KeyDef(c.getString(R.string.ctl_undo), code = Keys.UNDO, width = 2f, icon = R.drawable.ic_key_undo),
        KeyDef("", code = Keys.SPACE, width = 2f, icon = R.drawable.ic_m_space, role = Keys.ROLE_LETTER),
        KeyDef(c.getString(R.string.ctl_redo), code = Keys.REDO, width = 2f, icon = R.drawable.ic_key_redo),
        KeyDef("", code = Keys.ENTER, width = 1.7f, icon = R.drawable.ic_key_enter)))
    private val keys: List<Key> = rows.flatMapIndexed { n, row ->
        val all = row.sumOf { it.width.toDouble() }.toFloat(); var x = 0f
        row.map { k -> Key(k, n, x / all, k.width / all).also { x += k.width } }
    }
    private val scenes: List<Scene> = listOf(Keys.SHIFT, Keys.HOME, Keys.UNDO).map { code ->
        val demo = KeyHelp.demo(c, code)!!
        Scene(keys.indexOfFirst { it.def.code == code }, demo, KeyHelp.DemoView(c, look, demo))
    }
    private val total = scenes.sumOf { it.length }

    private val captions = listOf(R.string.hold_ask, R.string.hold_do, R.string.hold_see).map { c.getString(it) }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.get(c); textAlign = Paint.Align.CENTER }
    private val bold = TextPaint(tp).apply { typeface = android.graphics.Typeface.create(Fonts.get(c), android.graphics.Typeface.BOLD) }
    private val r = RectF()
    private val board = RectF()
    private val card = RectF()
    private val hand: Path = PathParser.createPathFromPathData(HANDPATH)
    private val ring = Path()
    private val part = Path()
    private val measure = PathMeasure()
    private val icons = HashMap<Long, android.graphics.drawable.Drawable?>()
    private val solid = 0xFF shl 24

    init { contentDescription = c.getString(R.string.hold_sub) }

    private fun ease(t: Float): Float { val x = t.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }
    /** Arrives a little past its goal and settles, as things with weight do. */
    private fun spring(t: Float): Float { val x = t.coerceIn(0f, 1f) - 1; return 1 + x * x * (2.4f * x + 1.4f) }
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun span(t: Int, from: Int, to: Int) = ((t - from) / (to - from).toFloat()).coerceIn(0f, 1f)
    private fun fade(color: Int, a: Float) = ColorUtils.setAlphaComponent(color, (255 * a.coerceIn(0f, 1f)).toInt())

    private fun place(k: Key, out: RectF) {
        val pad = 7 * d; val gap = 2.2f * d
        val h = (board.height() - 2 * pad) / rows.size
        val w = board.width() - 2 * pad
        out.set(board.left + pad + k.x * w + gap, board.top + pad + k.row * h + gap,
            board.left + pad + (k.x + k.w) * w - gap, board.top + pad + (k.row + 1) * h - gap)
    }

    override fun onDraw(cv: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (began == 0L) began = now
        val clock = if (at >= 0) at else now - began
        if (onFirstDone != null && clock >= scenes[0].length - CLOSE) { val f = onFirstDone; onFirstDone = null; post { f?.invoke() } }
        var t = (clock % total).toInt(); var n = 0
        while (t >= scenes[n].length) { t -= scenes[n].length; n++ }
        val s = scenes[n]
        val shut = OPEN + s.play
        val target = keys[s.key]

        val chip = 34 * d
        board.set(d, chip + 9 * d, width - d, height - d)
        val open = if (t < shut) spring(span(t, HELD, OPEN + 60)) else 1 - ease(span(t, shut, shut + 300))
        val seen = if (t < shut) ease(span(t, HELD, OPEN)) else 1 - ease(span(t, shut, shut + 300))

        // ---- the board
        val rad = 20 * d
        p.color = look.bg or solid
        cv.drawRoundRect(board, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = ColorUtils.setAlphaComponent(look.text, 0x24)
        cv.drawRoundRect(board, rad, rad, p)
        p.style = Paint.Style.FILL
        val hold = span(t, DOWN, HELD)
        val press = ease(span(t, DOWN - 60, DOWN + 110)) * (1 - ease(span(t, OPEN, OPEN + 220)))
        for (k in keys) if (k !== target) key(cv, k, 0f)
        key(cv, target, press)

        // ---- what is it? A mark over the key, until the hand is there
        place(target, r)
        val kx = r.centerX(); val ky = r.centerY()
        val ask = spring(span(t, 120, 520)) * (1 - ease(span(t, DOWN - 40, DOWN + 160)))
        if (ask > 0.01f) {
            val bob = sin(t / 260.0 * PI / 2).toFloat() * 2.2f * d
            val br = 15 * d * ask
            val by = r.top - 13 * d + bob
            p.color = fade(0xFF000000.toInt(), 0.22f * ask); cv.drawCircle(kx, by + 2 * d, br, p)
            val rim = look.onAccent or solid
            p.color = rim; cv.drawCircle(kx, by, br + 2.2f * d * ask, p)
            p.color = look.accent or solid; cv.drawCircle(kx, by, br, p)
            ring.rewind(); ring.moveTo(kx - 5 * d * ask, by + br * 0.86f); ring.lineTo(kx + 5 * d * ask, by + br * 0.86f)
            ring.lineTo(kx, by + br + 5.5f * d * ask); ring.close(); p.color = rim; cv.drawPath(ring, p)
            bold.color = look.onAccent or solid; bold.textSize = 18 * d * ask
            cv.drawText(captions[0].last().toString(), kx, by - (bold.descent() + bold.ascent()) / 2, bold)
        }

        // ---- held: a ring closes around the key
        if (hold > 0f && seen < 1f && t < shut) {
            val g = 1.5f * d
            val kr = min(look.radiusDp + 2f, 12f) * d
            ring.rewind()
            // from the top middle, clockwise
            ring.moveTo(kx, r.top - g); ring.lineTo(r.right + g - kr, r.top - g)
            ring.quadTo(r.right + g, r.top - g, r.right + g, r.top - g + kr); ring.lineTo(r.right + g, r.bottom + g - kr)
            ring.quadTo(r.right + g, r.bottom + g, r.right + g - kr, r.bottom + g); ring.lineTo(r.left - g + kr, r.bottom + g)
            ring.quadTo(r.left - g, r.bottom + g, r.left - g, r.bottom + g - kr); ring.lineTo(r.left - g, r.top - g + kr)
            ring.quadTo(r.left - g, r.top - g, r.left - g + kr, r.top - g); ring.close()
            measure.setPath(ring, false); part.rewind(); measure.getSegment(0f, measure.length * hold, part, true)
            p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = 7 * d; p.color = fade(look.accent, 0.25f * (1 - seen)); cv.drawPath(part, p)
            p.strokeWidth = 3 * d; p.color = fade(look.accent, 1 - seen); cv.drawPath(part, p)
            p.style = Paint.Style.FILL
            for (w in 0..1) {
                val q = ((t - DOWN) / 850f + w * 0.5f) % 1f
                p.color = fade(look.accent, 0.30f * (1 - q) * (1 - seen))
                cv.drawCircle(kx, ky, (10 + 30 * q) * d, p)
            }
        }

        // ---- the answer: a card that grows out of the key
        if (seen > 0.01f) {
            cv.save()
            part.rewind(); part.addRoundRect(board, rad, rad, Path.Direction.CW); cv.clipPath(part)
            p.color = fade(0xFF000000.toInt(), 0.46f * seen); cv.drawRect(board, p)
            cv.restore()
            val cw = min(board.width() - 26 * d, 330 * d); val ch = board.height() - 26 * d
            val sc = mix(0.12f, 1f, open)
            val cx = mix(kx, board.centerX(), open); val cy = mix(ky, board.centerY(), open)
            card.set(-cw / 2, -ch / 2, cw / 2, ch / 2)
            cv.save(); cv.translate(cx, cy); cv.scale(sc, sc)
            // solid almost at once: it grows as a thing, not as a ghost
            val body = if (t < shut) ease(span(t, HELD, HELD + 110)) else seen
            val whole = body < 0.99f
            if (whole) cv.saveLayerAlpha(card.left - 9 * d, card.top - 9 * d, card.right + 9 * d, card.bottom + 9 * d, (255 * body).toInt())
            p.color = 0x30000000; cv.drawRoundRect(card.left, card.top + 3 * d, card.right, card.bottom + 3 * d, rad, rad, p)
            p.color = look.popup or solid; cv.drawRoundRect(card, rad, rad, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.color = look.accent or solid
            cv.drawRoundRect(card, rad, rad, p); p.style = Paint.Style.FILL
            bold.color = look.onPopup or solid; bold.textSize = 15.5f * d
            cv.drawText(context.getString(s.demo.title), 0f, card.top + 25 * d, bold)
            tp.color = ColorUtils.setAlphaComponent(look.onPopup, 0xDD); tp.textSize = 12 * d
            val room = cw - 24 * d
            val text = context.getString(s.demo.text)
            val lines = wrap(text, room)
            var y = card.bottom - 13 * d - (lines.size - 1) * 16 * d
            val sceneBottom = y - 17 * d
            for (l in lines) { cv.drawText(l, 0f, y, tp); y += 16 * d }
            val vw = (cw - 22 * d).toInt(); val vh = (sceneBottom - card.top - 35 * d).toInt()
            if (vw > 0 && vh > 0) {
                if (s.view.width != vw || s.view.height != vh) s.view.layout(0, 0, vw, vh)
                s.view.at = (t - OPEN).coerceIn(0, s.play - 1).toLong()
                cv.translate(card.left + 11 * d, card.top + 35 * d)
                s.view.draw(cv)
            }
            if (whole) cv.restore()
            cv.restore()
        }

        // ---- the hand
        val come = ease(span(t, HAND, DOWN - 60)); val go = ease(span(t, OPEN + 40, OPEN + 420))
        val there = come * (1 - go)
        if (there > 0.01f) {
            val size = 62 * d / 24
            val lift = (1 - come) * 74 * d + go * 60 * d - 0f
            val dip = press * 2 * d
            place(target, r)
            cv.save()
            cv.translate(r.centerX() + lift * 0.55f, r.centerY() + lift + dip + 2 * d)
            cv.rotate(-14f + (1 - come) * 12f)
            val z = size * (1 + (1 - come) * 0.18f - 0.05f * press)
            cv.scale(z, z); cv.translate(-11.5f, -7f)
            p.color = fade(0xFF000000.toInt(), 0.26f * there)
            cv.save(); cv.translate(0.7f, 1.1f); cv.drawPath(hand, p); cv.restore()
            p.color = fade(0xFFFFFFFF.toInt(), there); cv.drawPath(hand, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 0.75f; p.strokeJoin = Paint.Join.ROUND
            p.color = fade(0xFF23262D.toInt(), there); cv.drawPath(hand, p)
            p.style = Paint.Style.FILL
            cv.restore()
        }

        // ---- and in words, above
        val step = if (t < DOWN - 60) 0 else if (t < HELD) 1 else 2
        val since = t - (if (step == 0) 0 else if (step == 1) DOWN - 60 else HELD)
        caption(cv, step, ease(since / 220f), chip)
        if (at < 0) postInvalidateOnAnimation()
    }

    private val wrapped = HashMap<String, List<String>>()

    /** At most two lines, parted at a space. */
    private fun wrap(s: String, room: Float): List<String> = wrapped.getOrPut("$room|$s") {
        if (tp.measureText(s) <= room) return@getOrPut listOf(s)
        var cut = -1; var i = s.indexOf(' ')
        while (i >= 0 && tp.measureText(s, 0, i) <= room) {
            // the lines as even as they get
            if (cut < 0 || i <= s.length * 0.56f) cut = i
            i = s.indexOf(' ', i + 1)
        }
        if (cut < 0) return@getOrPut listOf(TextUtils.ellipsize(s, tp, room, TextUtils.TruncateAt.END).toString())
        var rest = s.substring(cut + 1)
        while (tp.measureText(rest) > room) {
            val next = s.indexOf(' ', cut + 1)
            if (next < 0 || tp.measureText(s, 0, next) > room) { rest = TextUtils.ellipsize(rest, tp, room, TextUtils.TruncateAt.END).toString(); break }
            cut = next; rest = s.substring(cut + 1)
        }
        listOf(s.substring(0, cut), rest)
    }

    /** One pill whose words change with what is happening below. */
    private fun caption(cv: Canvas, step: Int, on: Float, h: Float) {
        bold.textSize = 13.5f * d
        fun wide(i: Int) = bold.measureText(captions[i]) + 34 * d
        val w = mix(wide(if (step == 0) 2 else step - 1), wide(step), on).coerceAtMost(width - 2 * d)
        r.set(width / 2f - w / 2, d, width / 2f + w / 2, h - d)
        val lit = if (step == 1) on else if (step == 2) 1 - on else 0f
        p.color = ColorUtils.blendARGB(ColorUtils.blendARGB(look.bg or solid, look.accent or solid, 0.22f), look.accent or solid, lit)
        cv.drawRoundRect(r, h / 2, h / 2, p)
        val ink = ColorUtils.blendARGB(look.text or solid, look.onAccent or solid, lit)
        bold.color = fade(ink, on)
        cv.drawText(captions[step], width / 2f, r.centerY() - (bold.descent() + bold.ascent()) / 2 + (1 - on) * 6 * d, bold)
    }

    private fun iconOf(k: KeyDef): Int = if (k.icon != 0) k.icon else when (k.code) {
        Keys.ARROW_UP -> R.drawable.ic_key_arrow_up
        Keys.ARROW_DOWN -> R.drawable.ic_key_arrow_down
        Keys.ARROW_LEFT -> R.drawable.ic_key_arrow_left
        Keys.ARROW_RIGHT -> R.drawable.ic_key_arrow_right
        Keys.DELETE -> R.drawable.ic_key_backspace
        else -> 0
    }

    private fun key(cv: Canvas, k: Key, down: Float) {
        place(k, r)
        val s = 1 - 0.08f * down
        val letter = k.def.role == Keys.ROLE_LETTER || k.def.code in ARROWS
        val fill = if (letter) look.key else look.fn
        val ink = (if (letter) look.text else look.fnText) or solid
        r.inset(r.width() * (1 - s) / 2, r.height() * (1 - s) / 2)
        val rad = min(look.radiusDp + 2f, 11f) * d
        p.color = ColorUtils.blendARGB(fill.mean or solid, if (ColorUtils.calculateContrast(look.accent or solid, fill.mean or solid) > 1.6) look.accent or solid else ink, 0.5f * down)
        cv.drawRoundRect(r, rad, rad, p)
        val icon = iconOf(k.def)
        val named = k.def.label.isNotEmpty() && k.def.label != "⌫" && icon != 0
        if (icon != 0) {
            val q = (min(19 * d, r.height() * (if (named) 0.42f else 0.5f)) * s).toInt()
            val cy = r.centerY() - if (named) r.height() * 0.13f else 0f
            icons.getOrPut(icon.toLong() shl 32 or (ink.toLong() and 0xFFFFFFFFL)) { KbChrome.icon(context, icon, ink) }?.let {
                val l = (r.centerX() - q / 2f).toInt(); val t = (cy - q / 2f).toInt()
                it.setBounds(l, t, l + q, t + q); it.draw(cv)
            }
        }
        if (named || icon == 0) {
            tp.color = if (named) ColorUtils.setAlphaComponent(ink, 0xCC) else ink
            tp.textSize = if (named) min(8.5f * d, r.height() * 0.2f) else 12 * d
            val y = if (named) r.bottom - r.height() * 0.16f else r.centerY() - (tp.descent() + tp.ascent()) / 2
            cv.drawText(TextUtils.ellipsize(k.def.label, tp, r.width() - 2 * d, TextUtils.TruncateAt.END).toString(), r.centerX(), y, tp)
        }
    }

    private val ARROWS = setOf(Keys.ARROW_UP, Keys.ARROW_DOWN, Keys.ARROW_LEFT, Keys.ARROW_RIGHT)
}
