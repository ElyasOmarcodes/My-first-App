package com.elyas.multiling

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.DrawableCompat

/**
 * The parts every page of the keyboard (emoji, kaomoji, clipboard, search)
 * is assembled from. They draw only from a [KbLook], so a page belongs to
 * whatever theme the keys wear.
 */
object KbChrome {

    fun dp(c: Context, v: Float): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun icon(c: Context, res: Int, color: Int, size: Int = 0): Drawable? {
        val d = try { AppCompatResources.getDrawable(c, res)?.mutate() } catch (_: Exception) { null } ?: return null
        DrawableCompat.setTint(d, color)
        if (size > 0) d.setBounds(0, 0, size, size)
        return d
    }

    /** A key-like fill (one colour or two) with rounded corners. */
    fun shape(f: Fill, radius: Float): GradientDrawable = GradientDrawable().apply {
        cornerRadius = radius
        if (f.c2 == 0) setColor(f.c1) else {
            colors = if (f.style == "sweep") intArrayOf(f.c1, f.c2, f.c1) else intArrayOf(f.c1, f.c2)
            gradientType = when (f.style) {
                "radial" -> GradientDrawable.RADIAL_GRADIENT.also { gradientRadius = radius * 2.4f }
                "sweep" -> GradientDrawable.SWEEP_GRADIENT
                else -> GradientDrawable.LINEAR_GRADIENT
            }
            orientation = when (f.dir) {
                "h" -> GradientDrawable.Orientation.LEFT_RIGHT
                "d1" -> GradientDrawable.Orientation.TL_BR
                "d2" -> GradientDrawable.Orientation.BL_TR
                else -> GradientDrawable.Orientation.TOP_BOTTOM
            }
        }
    }

    fun flat(color: Int, radius: Float, stroke: Int = 0, strokePx: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokePx > 0) setStroke(strokePx, stroke)
    }

    fun ripple(content: Drawable?, ink: Int, radius: Float): Drawable =
        RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 0x38)), content,
            flat(Color.WHITE, radius))

    /** The radius page elements share, following the keys' own corners. */
    fun radius(c: Context, lk: KbLook): Float = dp(c, (lk.radiusDp + 6f).coerceIn(10f, 20f)).toFloat()

    /** A button painted like a function key. */
    fun fnButton(c: Context, lk: KbLook, iconRes: Int, label: String?, name: String? = label, click: () -> Unit): View {
        val r = dp(c, 14f).toFloat()
        val v: View = if (label != null) TextView(c).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 14.5f
            maxLines = 1
            typeface = Fonts.get(c)
            setTextColor(lk.fnText)
        } else ImageView(c).apply {
            setImageDrawable(icon(c, iconRes, lk.fnText))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = dp(c, 8f)
            setPadding(p, p, p, p)
        }
        v.background = ripple(shape(lk.fn, r), lk.fnText, r)
        v.contentDescription = name
        v.setOnClickListener { click() }
        return v
    }

    /** Hold to delete faster and faster, as on the delete key itself.
     *  [action] is told how many words to take; 0 is one letter. */
    @SuppressLint("ClickableViewAccessibility")
    fun deleting(v: View, action: (Int) -> Unit) {
        var i = 0
        val again = object : Runnable {
            override fun run() {
                val since = android.os.SystemClock.uptimeMillis()
                action(DeleteRamp.words(i))
                v.postDelayed(this, DeleteRamp.rest(DeleteRamp.pause(i++), since))
            }
        }
        // what a screen reader's double tap reaches
        v.setOnClickListener { action(0) }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; i = 0; action(0); v.postDelayed(again, DeleteRamp.START_MS) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.isPressed = false; v.removeCallbacks(again) }
            }
            true
        }
    }

    /** A page arrives with a short rise, so switching pages reads as motion
     *  rather than as a flicker. */
    fun enter(v: View) {
        v.alpha = 0f
        v.translationY = dp(v.context, 14f).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(190).setInterpolator(DecelerateInterpolator(1.8f)).start()
    }
}

/**
 * The dock along the bottom of every page: back to where one came from at one end,
 * delete at the other, and between them the pages themselves — one tap from
 * any page to any other.
 */
@SuppressLint("ViewConstructor")
class PageDock(
    c: Context, private val lk: KbLook, back: KeyDef, backName: String, active: Int,
    onCode: (Int) -> Unit, onDelete: (Int) -> Unit
) : LinearLayout(c) {

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        val d = { v: Float -> KbChrome.dp(c, v) }
        setPadding(d(6f), d(4f), d(6f), d(6f))
        val side = LayoutParams(d(56f), LayoutParams.MATCH_PARENT)
        addView(KbChrome.fnButton(c, lk, back.icon, back.label.ifEmpty { null }, backName) { onCode(Keys.ABC) }, side)

        val mid = LinearLayout(c)
        mid.gravity = Gravity.CENTER
        mid.background = KbChrome.flat(lk.card, d(16f).toFloat())
        val tabs = listOf(
            Triple(Keys.EMOJI, R.drawable.ic_key_emoji, R.string.menu_emoji),
            Triple(Keys.KAOMOJI, R.drawable.ic_key_kaomoji, R.string.menu_kaomoji),
            Triple(Keys.CLIPBOARD, R.drawable.ic_key_clipboard, R.string.menu_clipboard),
            Triple(Keys.NUMPAD, R.drawable.ic_key_numpad, R.string.menu_numbers),
            Triple(Keys.EDIT_PANEL, R.drawable.ic_key_control, R.string.menu_control)
        )
        for ((code, res, name) in tabs) {
            val on = code == active
            val iv = ImageView(c)
            iv.setImageDrawable(KbChrome.icon(c, res, if (on) lk.onAccent else lk.onCardDim))
            iv.scaleType = ImageView.ScaleType.CENTER_INSIDE
            iv.setPadding(d(6f), d(7f), d(6f), d(7f))
            iv.contentDescription = c.getString(name)
            iv.isSelected = on
            val r = d(12f).toFloat()
            iv.background = KbChrome.ripple(if (on) KbChrome.flat(lk.accent, r) else null, lk.onCard, r)
            if (!on) iv.setOnClickListener { onCode(code) }
            mid.addView(iv, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(d(3f), d(3f), d(3f), d(3f)) })
        }
        addView(mid, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(d(6f), 0, d(6f), 0) })

        val del = KbChrome.fnButton(c, lk, R.drawable.ic_key_backspace, null, c.getString(R.string.a11y_delete)) {}
        KbChrome.deleting(del, onDelete)
        addView(del, side)
    }
}

/**
 * A row of tabs whose accent pill glides from one to the next. The pill is
 * drawn, not a view per tab, so it can also follow the page as it scrolls.
 */
@SuppressLint("ViewConstructor")
class TabRail(
    c: Context, private val lk: KbLook, private val tabs: List<View>, minTabDp: Float,
    private val onPick: (Int) -> Unit
) : HorizontalScrollView(c) {

    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lk.accentSoft }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lk.accent }
    private val rect = RectF()
    private var x0 = 0f
    private var w0 = 0f
    private var anim: ValueAnimator? = null
    var selected = -1
        private set

    private val row = object : LinearLayout(c) {
        override fun dispatchDraw(canvas: Canvas) {
            if (w0 > 0f) {
                val m = KbChrome.dp(c, 3f).toFloat()
                rect.set(x0 + m, m, x0 + w0 - m, height - m)
                val r = KbChrome.dp(c, 12f).toFloat()
                canvas.drawRoundRect(rect, r, r, pill)
                val h = KbChrome.dp(c, 2.5f).toFloat()
                val lw = w0 * 0.30f
                rect.set(x0 + w0 / 2 - lw / 2, height - m - h, x0 + w0 / 2 + lw / 2, height - m)
                canvas.drawRoundRect(rect, h, h, line)
            }
            super.dispatchDraw(canvas)
        }
    }

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFillViewport = true
        row.setWillNotDraw(false)
        row.layoutDirection = View.LAYOUT_DIRECTION_LTR
        for ((i, t) in tabs.withIndex()) {
            t.minimumWidth = KbChrome.dp(c, minTabDp)
            t.alpha = 0.62f
            t.setOnClickListener { onPick(i) }
            row.addView(t, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    fun select(i: Int, animate: Boolean = true) {
        if (i == selected || i !in tabs.indices) return
        tabs.getOrNull(selected)?.alpha = 0.62f
        selected = i
        val t = tabs[i]
        t.alpha = 1f
        if (!animate || t.width == 0) {
            row.post { place(); row.invalidate() }
            return
        }
        val fx = x0; val fw = w0
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 210
            interpolator = DecelerateInterpolator(1.7f)
            addUpdateListener {
                val k = it.animatedValue as Float
                x0 = fx + (t.left - fx) * k
                w0 = fw + (t.width - fw) * k
                row.invalidate()
            }
            start()
        }
        smoothScrollTo(t.left - (width - t.width) / 2, 0)
    }

    private fun place() {
        val t = tabs.getOrNull(selected) ?: return
        x0 = t.left.toFloat(); w0 = t.width.toFloat()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (changed) place()
    }
}
