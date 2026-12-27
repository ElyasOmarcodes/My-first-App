package com.elyas.multiling

import androidx.core.graphics.ColorUtils

/**
 * The colours of the suggestion strip. A word's colour says how well it fits
 * what was typed: the best one wears the full accent, and the weaker the fit
 * the closer the colour comes to that of plain text (white on dark themes).
 */
object SuggTint {
    /** Behind the leader by this much (in nats: 150 times less likely), a
     *  word is plain text. */
    private const val SPAN = 5f
    /** Where the words after the leader start. */
    private const val SECOND = 0.75f

    /** How well a word fits, 0…1, from its [score] and the best score among
     *  the words. Only the [leader] itself gets the whole colour. */
    fun match(score: Float, best: Float, leader: Boolean): Float =
        if (leader) 1f else SECOND * (1f - (best - score) / SPAN).coerceIn(0f, 1f)

    /** The same for words that come ranked but without scores. */
    fun ranked(i: Int): Float = if (i == 0) 1f else (SECOND - 0.22f * (i - 1)).coerceAtLeast(0f)

    fun color(look: KbLook, match: Float): Int =
        ColorUtils.blendARGB(look.text, full(look), match.coerceIn(0f, 1f))

    /** The accent, moved towards the text only as far as it takes to be
     *  readable on the strip (yellow on a light theme, say). */
    private fun full(look: KbLook): Int {
        val bg = look.bg or (0xFF shl 24)
        var t = 0f
        while (t < 1f) {
            val c = ColorUtils.blendARGB(look.accent, look.text, t) or (0xFF shl 24)
            if (ColorUtils.calculateContrast(c, bg) >= 3.0) return c
            t += 0.1f
        }
        return look.text
    }
}
