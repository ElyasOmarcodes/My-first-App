package com.elyas.multiling

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils

/**
 * The chips of the suggestion strip: copied text, e-mail addresses, and the
 * colours for saved passwords ([InlineFill]). One shape for all three: a
 * pill in a wash of the theme's accent with a fine edge, and a round badge
 * that says what it holds.
 */
object Chips {
    const val HEIGHT_DP = 34f

    /** How much accent the fill and the edge of a chip take. */
    fun wash(lk: KbLook): Float = if (lk.dark) 0.28f else 0.17f
    private fun edge(lk: KbLook): Float = if (lk.dark) 0.60f else 0.50f

    /** Writing that can be read on a chip in this theme. */
    fun ink(lk: KbLook): Int {
        val face = ColorUtils.blendARGB(lk.bg or OPAQUE, lk.accent or OPAQUE, wash(lk))
        val own = lk.text or OPAQUE
        return if (ColorUtils.calculateContrast(own, face) >= 4.0) own
            else if (ColorUtils.calculateLuminance(face) > 0.4) 0xFF1C1B22.toInt() else 0xFFFFFFFF.toInt()
    }

    private const val OPAQUE = 0xFF shl 24

    private fun faded(color: Int, a: Float) = ColorUtils.setAlphaComponent(color, (a * 255).toInt())

    private val LINK = Regex("^(https?://|www\\.)\\S+$", RegexOption.IGNORE_CASE)
    private val CODE = Regex("^\\p{Nd}{4,8}$")
    private val PHONE = Regex("^\\+?[\\p{Nd} ()-]{9,17}$")

    /** Something copied, ready to paste. */
    fun clip(tv: TextView, lk: KbLook, copied: String, alone: Boolean) {
        val c = tv.context
        val t = copied.trim()
        val code = CODE.matches(t)
        val icon = when {
            EmailText.isAddress(t) -> R.drawable.ic_m_at
            LINK.matches(t) -> R.drawable.ic_m_globe
            code -> R.drawable.ic_m_shield
            PHONE.matches(t) -> R.drawable.ic_m_call
            else -> R.drawable.ic_m_paste
        }
        tv.text = (if (icon == R.drawable.ic_m_globe) t.replace(Regex("^(https?://)?(www\\.)?", RegexOption.IGNORE_CASE), "") else t)
            .take(80).replace(Regex("\\s+"), " ")
        dress(tv, lk, true, Badge(c, lk.accent, KbChrome.icon(c, icon, lk.onAccent), null))
        tv.textSize = if (code) 15f else 13.5f
        tv.letterSpacing = if (code) 0.12f else 0f
        tv.maxWidth = KbChrome.dp(c, if (alone) 250f else 170f)
    }

    /** An e-mail address: its first letter as the badge, the part that tells
     *  addresses apart in full ink, the domain behind it. */
    fun mail(tv: TextView, lk: KbLook, address: String, first: Boolean) {
        val c = tv.context
        val at = address.indexOf('@').coerceAtLeast(0)
        tv.text = SpannableString(address).apply {
            setSpan(ForegroundColorSpan(faded(ink(lk), 0.66f)), at, address.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        dress(tv, lk, first, Badge(c, if (first) lk.accent else ColorUtils.blendARGB(lk.bg or OPAQUE, lk.accent or OPAQUE, 0.62f),
            null, address.take(1).uppercase(), lk.onAccent))
        tv.textDirection = View.TEXT_DIRECTION_LTR
        tv.textSize = 13.5f
        tv.maxWidth = KbChrome.dp(c, 270f)
    }

    private fun dress(tv: TextView, lk: KbLook, strong: Boolean, badge: Badge) {
        val c = tv.context
        val r = KbChrome.dp(c, HEIGHT_DP / 2).toFloat()
        val a = wash(lk) * if (strong) 1f else 0.6f
        val pill = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(faded(lk.accent, a * 1.2f), faded(lk.accent, a * 0.8f)))
        pill.cornerRadius = r
        pill.setStroke(KbChrome.dp(c, 1f), faded(lk.accent, edge(lk) * if (strong) 1f else 0.55f))
        tv.background = KbChrome.ripple(pill, lk.accent, r)
        tv.setTextColor(ink(lk))
        tv.maxLines = 1
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.gravity = Gravity.CENTER_VERTICAL
        // the badge stands where the reading begins
        val rtl = tv.text.firstOrNull { it.isLetter() }?.let { Character.getDirectionality(it).toInt() in 1..2 } == true
        val near = KbChrome.dp(c, 6f); val far = KbChrome.dp(c, 14f)
        tv.compoundDrawablePadding = KbChrome.dp(c, 8f)
        if (rtl) { tv.setCompoundDrawables(null, null, badge, null); tv.setPadding(far, 0, near, 0) }
        else { tv.setCompoundDrawables(badge, null, null, null); tv.setPadding(near, 0, far, 0) }
        tv.layoutParams = LinearLayout.LayoutParams(-2, KbChrome.dp(c, HEIGHT_DP)).apply {
            gravity = Gravity.CENTER_VERTICAL
            val m = KbChrome.dp(c, 4f)
            setMargins(m, 0, m, 0)
        }
    }

    /** A chip grows into its place, each a moment after the one before. */
    fun enter(v: View, order: Int) {
        v.alpha = 0f
        v.scaleX = 0.88f
        v.scaleY = 0.88f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(order * 35L).setDuration(210)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
    }

    /** A small filled circle with an icon or a letter in it. */
    private class Badge(c: Context, private val fill: Int, private val icon: Drawable?,
                        private val letter: String?, ink: Int = 0) : Drawable() {
        private val size = KbChrome.dp(c, 23f)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textAlign = Paint.Align.CENTER
            textSize = size * 0.56f
            typeface = android.graphics.Typeface.create(Fonts.get(c), android.graphics.Typeface.BOLD)
        }
        init { setBounds(0, 0, size, size) }
        override fun getIntrinsicWidth() = size
        override fun getIntrinsicHeight() = size
        override fun draw(canvas: Canvas) {
            val b = bounds
            paint.color = fill
            canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), b.width() / 2f, paint)
            icon?.let {
                val p = (b.width() * 0.21f).toInt()
                it.setBounds(b.left + p, b.top + p, b.right - p, b.bottom - p)
                it.draw(canvas)
            }
            letter?.let { canvas.drawText(it, b.exactCenterX(), b.exactCenterY() - (text.ascent() + text.descent()) / 2, text) }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(filter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
