package com.elyas.multiling

import android.annotation.SuppressLint
import com.google.android.material.color.utilities.Hct
import com.google.android.material.color.utilities.TonalPalette

/**
 * Turns one colour — the app's primary colour — into everything built on it:
 * the colour roles of the app's screens and the parts of the dynamic
 * keyboard theme, for day and for night.
 *
 * All steps are taken in HCT, where "tone" is perceived lightness: two
 * colours of the same tone are equally readable whatever their hue, so a
 * yellow and a blue seed both give keys whose labels can be read.
 *
 * Pure arithmetic with no Android types, so tools/colors generates the ten
 * preset palettes in res/values from the very same code.
 */
@SuppressLint("RestrictedApi")
object AccentScheme {

    /** Contrast of two tones, per WCAG. */
    private fun contrast(a: Double, b: Double): Double {
        fun y(t: Double) = if (t > 8.0) Math.pow((t + 16) / 116.0, 3.0) else t / 903.3
        val l = maxOf(y(a), y(b)); val d = minOf(y(a), y(b))
        return (l + 0.05) / (d + 0.05)
    }

    class Tones(seed: Int) {
        val hct: Hct = Hct.fromInt(seed)
        val hue = hct.hue
        /** A grey seed stays grey; anything with a hue gets enough of it. */
        val chroma = if (hct.chroma < 8) hct.chroma else hct.chroma.coerceIn(40.0, 90.0)
        val accent: TonalPalette = TonalPalette.fromHueAndChroma(hue, chroma)
        val soft: TonalPalette = TonalPalette.fromHueAndChroma(hue, minOf(chroma, 26.0))
        val neutral: TonalPalette = TonalPalette.fromHueAndChroma(hue, minOf(chroma, 3.5))
        val neutral2: TonalPalette = TonalPalette.fromHueAndChroma(hue, minOf(chroma, 7.0))
    }

    /** The full-strength fill of a seed, and the colour written on it. */
    fun fill(t: Tones, night: Boolean): Pair<Int, Int> {
        // yellows and limes lose their character when darkened, so they stay
        // light and carry dark labels; everything else carries white
        val seedTone = t.hct.tone
        val bright = seedTone >= 66
        val tone = when {
            bright -> seedTone.coerceIn(70.0, 80.0)
            night -> seedTone.coerceIn(42.0, 52.0)
            else -> seedTone.coerceIn(40.0, 54.0)
        }
        val onTone = if (contrast(100.0, tone) >= 3.0) 100.0 else 12.0
        return t.accent.getHct(tone).toInt() to
            (if (onTone == 100.0) 0xFFFFFFFF.toInt() else t.accent.getHct(onTone).toInt())
    }

    fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    /** App colour roles, in the order of the generated resources. */
    fun roles(seed: Int, night: Boolean): LinkedHashMap<String, Int> {
        val t = Tones(seed)
        fun a(n: Int) = t.accent.getHct(n.toDouble()).toInt()
        fun s(n: Int) = t.soft.getHct(n.toDouble()).toInt()
        fun n(n: Double) = t.neutral.getHct(n).toInt()
        fun v(n: Double) = t.neutral2.getHct(n).toInt()
        val (fill, _) = fill(t, night)
        val fillTone = Hct.fromInt(fill).tone
        val m = LinkedHashMap<String, Int>()
        if (!night) {
            // primary is also a text colour on white, so it is never lighter
            // than tone 48
            val p = t.hct.tone.coerceIn(38.0, 48.0)
            m["primary"] = t.accent.getHct(p).toInt()
            m["on_primary"] = 0xFFFFFFFF.toInt()
            m["primary_container"] = t.accent.getHct(91.0).toInt()
            m["on_primary_container"] = a(14)
            m["inverse_primary"] = a(80)
            m["secondary"] = s(42)
            m["on_secondary"] = 0xFFFFFFFF.toInt()
            m["secondary_container"] = s(92)
            m["on_secondary_container"] = s(16)
            m["background"] = n(97.0)
            m["on_surface"] = n(10.0)
            m["surface_variant"] = v(91.0)
            m["on_surface_variant"] = v(41.0)
            m["outline"] = v(58.0)
            m["outline_variant"] = v(89.5)
            m["sc_lowest"] = 0xFFFFFFFF.toInt()
            m["sc_low"] = n(98.0)
            m["sc"] = n(95.5)
            m["sc_high"] = n(93.5)
            m["sc_highest"] = n(91.0)
            m["card"] = 0xFFFFFFFF.toInt()
            m["card_stroke"] = v(91.5)
            m["nav_bar"] = 0xFFFFFFFF.toInt()
            // text on the gradient cards is white: keep both ends dark enough
            val g = minOf(fillTone, 50.0)
            m["grad_a"] = t.accent.getHct(g - 4).toInt()
            m["grad_b"] = t.accent.getHct(g + 9).toInt()
            m["profile_a"] = t.soft.getHct(92.0).toInt()
            m["glow"] = withAlpha(fill, 0x59)
            m["tone_bg"] = t.soft.getHct(93.0).toInt()
        } else {
            m["primary"] = a(80)
            m["on_primary"] = a(20)
            m["primary_container"] = a(30)
            m["on_primary_container"] = a(91)
            m["inverse_primary"] = a(45)
            m["secondary"] = s(80)
            m["on_secondary"] = s(21)
            m["secondary_container"] = s(22)
            m["on_secondary_container"] = s(91)
            m["background"] = n(5.5)
            m["on_surface"] = n(90.0)
            m["surface_variant"] = v(18.0)
            m["on_surface_variant"] = v(70.0)
            m["outline"] = v(50.0)
            m["outline_variant"] = v(20.0)
            m["sc_lowest"] = n(3.5)
            m["sc_low"] = n(9.0)
            m["sc"] = n(11.0)
            m["sc_high"] = n(15.0)
            m["sc_highest"] = n(19.5)
            m["card"] = n(9.5)
            m["card_stroke"] = v(16.5)
            m["nav_bar"] = n(12.5)
            m["grad_a"] = a(32)
            m["grad_b"] = a(44)
            m["profile_a"] = t.soft.getHct(13.0).toInt()
            m["glow"] = withAlpha(a(60), 0x66)
            m["tone_bg"] = t.soft.getHct(19.0).toInt()
        }
        m["scrim_mid"] = withAlpha(m["background"]!!, 0xCC)
        m["scrim_clear"] = withAlpha(m["background"]!!, 0)
        return m
    }
}
