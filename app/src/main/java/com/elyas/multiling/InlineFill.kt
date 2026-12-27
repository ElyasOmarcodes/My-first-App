package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InlineSuggestionsRequest
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.common.ImageViewStyle
import androidx.autofill.inline.common.TextViewStyle
import androidx.autofill.inline.common.ViewStyle
import androidx.autofill.inline.v1.InlineSuggestionUi
import androidx.core.graphics.ColorUtils

/**
 * Saved passwords, names and codes from the phone's password manager, shown
 * in the suggestion strip (Android 11 and later).
 *
 * The keyboard says how the chips should look; Android and the password
 * manager draw them. The keyboard cannot read what they say, and what is
 * picked goes straight into the app's fields.
 */
object InlineFill {
    const val PREF = "autofill_bar"
    const val HEIGHT_DP = 36f

    @RequiresApi(30)
    @SuppressLint("RestrictedApi")
    fun request(c: Context, lk: KbLook): InlineSuggestionsRequest {
        fun dp(v: Float) = KbChrome.dp(c, v)
        val face = ColorUtils.compositeColors(lk.accentSoft, lk.bg or (0xFF shl 24))
        val ink = if (ColorUtils.calculateContrast(lk.text or (0xFF shl 24), face) >= 4.0) lk.text or (0xFF shl 24)
            else if (ColorUtils.calculateLuminance(face) > 0.4) 0xFF1C1B22.toInt() else 0xFFFFFFFF.toInt()
        fun chip() = ViewStyle.Builder()
            .setBackground(Icon.createWithResource(c, R.drawable.bg_fill_chip).setTint(face))
            .setPadding(dp(12f), 0, dp(12f), 0).build()
        fun icon() = ImageViewStyle.Builder().setLayoutMargin(0, 0, 0, 0).build()
        val style = InlineSuggestionUi.newStyleBuilder()
            .setSingleIconChipStyle(chip())
            .setChipStyle(chip())
            .setStartIconStyle(icon())
            .setTitleStyle(TextViewStyle.Builder().setLayoutMargin(dp(6f), 0, dp(4f), 0)
                .setTextColor(ink).setTextSize(14f).build())
            .setSubtitleStyle(TextViewStyle.Builder().setLayoutMargin(0, 0, dp(4f), 0)
                .setTextColor(ColorUtils.setAlphaComponent(ink, 0xB4)).setTextSize(12f).build())
            .setEndIconStyle(icon())
            .build()
        val styles = UiVersions.newStylesBuilder().addStyle(style).build()
        val h = dp(HEIGHT_DP)
        val spec = InlinePresentationSpec.Builder(Size(dp(40f), h), Size(dp(280f), h)).setStyle(styles).build()
        return InlineSuggestionsRequest.Builder(listOf(spec)).setMaxSuggestionCount(5).build()
    }
}

/**
 * The row the chips sit in. Each chip is a surface of its own that Android
 * lays over this window, so it does not respect the edges of a scrolling
 * row; its visible part has to be cut out by hand.
 */
@SuppressLint("ViewConstructor")
class FillStrip(c: Context, private val onClose: () -> Unit) : LinearLayout(c) {
    private val row = LinearLayout(c)
    private val close = ImageView(c)
    private val scroll = object : HorizontalScrollView(c) {
        override fun onScrollChanged(l: Int, t: Int, ol: Int, ot: Int) { super.onScrollChanged(l, t, ol, ot); clip() }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); clip() }
    }

    init {
        gravity = Gravity.CENTER_VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        visibility = View.GONE
        close.scaleType = ImageView.ScaleType.CENTER
        close.contentDescription = c.getString(R.string.help_close)
        close.setOnClickListener { onClose() }
        addView(close, LayoutParams(KbChrome.dp(c, 40f), LayoutParams.MATCH_PARENT))
        row.gravity = Gravity.CENTER_VERTICAL
        scroll.isHorizontalScrollBarEnabled = false
        scroll.isFillViewport = true
        scroll.addView(row, FrameLayout.LayoutParams(-2, -1))
        addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }

    fun show(chips: List<View>, lk: KbLook) {
        setBackgroundColor(lk.bg)
        close.setImageDrawable(KbChrome.icon(context, R.drawable.ic_key_arrow_left, lk.hint))
        close.background = KbChrome.ripple(null, lk.text, KbChrome.dp(context, 14f).toFloat())
        row.removeAllViews()
        val m = KbChrome.dp(context, 4f)
        for (v in chips) {
            // Android has given each chip its size; measured afresh, the
            // first would fill the row and push the others out of sight
            val own = v.layoutParams
            row.addView(v, LayoutParams(own?.width ?: -2, own?.height ?: -2).apply { setMargins(m, 0, m, 0) })
        }
        scroll.scrollTo(0, 0)
        visibility = View.VISIBLE
        post { clip() }
    }

    fun hide() {
        row.removeAllViews()
        visibility = View.GONE
    }

    private fun clip() {
        for (i in 0 until row.childCount) {
            val v = row.getChildAt(i)
            val r = Rect(0, 0, scroll.width, scroll.height)
            scroll.offsetRectIntoDescendantCoords(v, r)
            v.clipBounds = r
        }
    }
}
