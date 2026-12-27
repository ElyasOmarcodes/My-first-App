package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.utilities.TonalPalette

/** What a key is painted with: one colour, or two and how they blend. */
class Fill(
    val c1: Int,
    /** 0 = a single colour */
    val c2: Int = 0,
    /** "linear" | "radial" | "sweep" */
    val style: String = "linear",
    /** linear only: "v" top→bottom, "h" side→side, "d1" ↘, "d2" ↗ */
    val dir: String = "v"
) {
    /** The colour the eye reads the key as. */
    val mean: Int get() = if (c2 == 0) c1 else ColorUtils.blendARGB(c1, c2, 0.5f)
}

/**
 * Everything the keyboard is painted with, resolved once from the settings:
 * keys, the strip above them, and every page (emoji, clipboard, numbers …)
 * and popup. All of them read their colours from here, so any theme — bundled,
 * dynamic, or the user's own — reaches the whole keyboard.
 */
class KbLook(
    val dark: Boolean,
    val bg: Int,
    /** letter keys */
    val key: Fill, val text: Int, val hint: Int,
    /** shift, delete, 123 … */
    val fn: Fill, val fnText: Int, val fnHint: Int,
    val space: Fill, val spaceText: Int,
    /** the enter key */
    val action: Fill, val actionText: Int, val actionHint: Int,
    /** selection, active shift, caret of the design */
    val accent: Int, val onAccent: Int,
    /** popups: key preview, long-press letters, menus */
    val popup: Int, val onPopup: Int,
    /** cards on the pages: a clip, a kaomoji, the search field */
    val card: Int, val onCard: Int, val onCardDim: Int, val cardStroke: Int,
    val stroke: Int, val strokeDp: Float,
    val shadow: Int, val shadowDp: Float,
    val radiusDp: Float, val gapDp: Float,
    val fontScale: Float, val hintScale: Float,
    val hints: Boolean, val preview: Boolean, val vazir: Boolean
) {
    /** The accent as a soft wash, for selected tabs and chips. */
    val accentSoft: Int get() = ColorUtils.blendARGB(bg, accent, if (dark) 0.30f else 0.18f)

    fun pressed(f: Fill, label: Int): Int = ColorUtils.blendARGB(f.mean, label, if (dark) 0.22f else 0.16f)

    companion object {
        const val DYNAMIC = "p_dynamic"

        private class Base(val bg: Int, val key: Int, val fn: Int, val text: Int, val hint: Int, val accent: Int)

        private fun c(v: Long) = v.toInt()

        private fun base(name: String): Base = when (name) {
            "light" -> Base(c(0xFFE8EAED), c(0xFFFFFFFF), c(0xFFD2D6DB), c(0xFF202124), c(0xFF6B7280), c(0xFF1A73E8))
            "black" -> Base(c(0xFF000000), c(0xFF141414), c(0xFF0A0A0A), Color.WHITE, c(0xFF8899AA), c(0xFF4FA3FF))
            "blue" -> Base(c(0xFF0D1B2A), c(0xFF1B3A5C), c(0xFF122A44), Color.WHITE, c(0xFF9FC2E8), c(0xFF64B5F6))
            "green" -> Base(c(0xFF0F1A12), c(0xFF1E3A26), c(0xFF16291B), Color.WHITE, c(0xFFA5D6A7), c(0xFF66BB6A))
            else -> Base(c(0xFF15171B), c(0xFF272B33), c(0xFF1D2026), Color.WHITE, c(0xFF9AA7C7), c(0xFF4FA3FF))
        }

        fun luminance(color: Int): Double = ColorUtils.calculateLuminance(color or (0xFF shl 24))

        /** Black or white, whichever reads better on [color]. */
        fun on(color: Int): Int =
            if (ColorUtils.calculateContrast(Color.WHITE, color or (0xFF shl 24)) >= 2.6) Color.WHITE else c(0xFF16161A)

        /** [color] if it stands out from [back], else the nearest that does. */
        private fun legible(color: Int, back: Int, min: Double): Int {
            val b = back or (0xFF shl 24)
            var x = color or (0xFF shl 24)
            val to = if (luminance(b) > 0.4) Color.BLACK else Color.WHITE
            var i = 0
            while (i < 8 && ColorUtils.calculateContrast(x, b) < min) { x = ColorUtils.blendARGB(x, to, 0.18f); i++ }
            return x
        }

        /** Colour-mode pref ("1" one colour / "2" gradient), falling back to
         *  the pre-1.13 boolean switch so older saved themes keep working. */
        fun gradientOn(p: SharedPreferences, prefix: String): Boolean =
            when (p.getString("${prefix}_mode", null)) {
                "2" -> true
                "1" -> false
                else -> p.getBoolean("${prefix}_grad_on", false)
            }

        private fun fill(p: SharedPreferences, prefix: String, def: Fill): Fill {
            if (!p.contains(prefix)) return def
            val c1 = p.getInt(prefix, def.c1)
            if (!gradientOn(p, prefix)) return Fill(c1)
            return Fill(c1, p.getInt("${prefix}_grad", 0),
                p.getString("${prefix}_grad_style", "linear") ?: "linear",
                p.getString("${prefix}_grad_dir", "v") ?: "v")
        }

        fun isDynamic(p: SharedPreferences) = p.getString("theme", null) == DYNAMIC

        fun from(c: Context, p: SharedPreferences): KbLook =
            from(p, AppLook.wantsNight(c), AppColor.seed(p))

        fun from(p: SharedPreferences, night: Boolean, seed: Int): KbLook {
            val name = p.getString("theme", "dark") ?: "dark"
            // the dynamic theme is a base like any other: a colour the user
            // sets in the studio replaces that part of it and only that part
            val d = if (name == DYNAMIC) dynamic(seed, night, p.getString("dyn_tone", "vivid") == "soft") else null
            val b = base(name)
            val custom = p.getBoolean("col_custom", false)
            fun col(key: String, def: Int) = if (custom) p.getInt(key, def) else def
            fun has(key: String) = custom && p.contains(key)

            val bg = col("col_bg", d?.bg ?: b.bg)
            val dark = luminance(bg) < 0.32
            val keyDef = d?.key ?: Fill(b.key)
            val fnDef = d?.fn ?: Fill(b.fn)
            val key = if (custom) fill(p, "col_key", keyDef) else keyDef
            val fn = if (custom) fill(p, "col_special", fnDef) else fnDef
            val text = col("col_text", d?.text ?: b.text)
            val hint = col("col_hint", d?.hint ?: b.hint)
            // a dynamic function key carries its own label colour; elsewhere
            // the letters' colour covers both until the user parts them
            val fnText = when {
                has("col_fn_text") -> p.getInt("col_fn_text", text)
                d != null && !has("col_special") -> d.fnText
                d != null -> on(fn.mean)
                else -> text
            }
            val fnHint = if (d != null || has("col_fn_text")) ColorUtils.setAlphaComponent(fnText, 0xB4) else hint
            val accent = when {
                has("col_accent") -> p.getInt("col_accent", b.accent) or (0xFF shl 24)
                d != null -> d.accent
                else -> if (luminance(key.mean) > 0.5) c(0xFF1A73E8) else b.accent
            }
            // the enter key: the function keys' look unless given its own
            val enterOwn = has("col_enter")
            val action = when {
                enterOwn -> Fill(p.getInt("col_enter", fn.c1))
                d != null && !has("col_special") -> d.action
                else -> fn
            }
            val actionText = when {
                enterOwn -> on(action.c1)
                d != null && !has("col_special") -> d.actionText
                else -> fnText
            }
            // the space bar: a letter key in the classic themes, a function
            // key in the dynamic one
            val spaceIsKey = d == null || (has("col_key") && !has("col_special"))
            val space = if (spaceIsKey) key else fn
            val keyMean = key.mean or (0xFF shl 24)
            val popup = d?.popup?.takeIf { !has("col_key") }
                ?: ColorUtils.blendARGB(keyMean, text or (0xFF shl 24), if (luminance(keyMean) > 0.5) 0.04f else 0.14f)
            val card = d?.card?.takeIf { !has("col_key") } ?: run {
                // a page of cards in the keys' colour; if the keys barely
                // differ from the background, lift the cards a little
                if (ColorUtils.calculateContrast(keyMean, bg or (0xFF shl 24)) < 1.08)
                    ColorUtils.blendARGB(keyMean, text or (0xFF shl 24), 0.08f) else keyMean
            }
            val onCard = legible(text, card, 4.0)
            val stroke = when {
                has("col_stroke") -> p.getInt("col_stroke", hint)
                else -> ColorUtils.setAlphaComponent(hint, 0x60)
            }
            val strokeDp = if (p.contains("stroke_w")) p.getInt("stroke_w", 0) / 4f
                else if (p.getBoolean("key_border", false)) 1f else 0f
            return KbLook(
                dark = dark, bg = bg,
                key = key, text = text, hint = hint,
                fn = fn, fnText = fnText, fnHint = fnHint,
                space = space, spaceText = if (spaceIsKey) text else fnText,
                action = action, actionText = actionText,
                actionHint = if (enterOwn || d != null) ColorUtils.setAlphaComponent(actionText, 0xB4) else hint,
                accent = accent, onAccent = if (d != null && !has("col_accent")) d.onAccent else on(accent),
                popup = popup, onPopup = legible(text, popup, 4.0),
                card = card, onCard = onCard, onCardDim = ColorUtils.blendARGB(onCard, card, 0.42f),
                cardStroke = ColorUtils.blendARGB(card, onCard, 0.10f),
                stroke = stroke, strokeDp = strokeDp,
                shadow = ColorUtils.blendARGB(bg or (0xFF shl 24), Color.BLACK, if (dark) 0.55f else 0.20f),
                shadowDp = p.getInt("key_shadow", 0) / 2f,
                radiusDp = p.getInt("corner_radius", 6).toFloat(),
                gapDp = p.getInt("key_gap", 2) / 1.33f,
                fontScale = p.getInt("font_scale", 64) / 100f,
                hintScale = p.getInt("hint_scale", 96) / 100f,
                hints = p.getBoolean("hints", true),
                preview = p.getBoolean("preview", true),
                vazir = p.getBoolean("key_font_vazir", false)
            )
        }

        private class Dyn(
            val bg: Int, val key: Fill, val text: Int, val hint: Int, val fn: Fill, val fnText: Int,
            val action: Fill, val actionText: Int, val accent: Int, val onAccent: Int, val popup: Int, val card: Int
        )

        /**
         * The dynamic theme: letters white by day and black by night, every
         * other key in the app's primary colour, on a background that is the
         * palest (or deepest) breath of the same hue — so any colour the
         * user picks gives a keyboard that belongs together.
         */
        @SuppressLint("RestrictedApi")
        private fun dynamic(seed: Int, night: Boolean, soft: Boolean): Dyn {
            val t = AccentScheme.Tones(seed)
            val (f, onF) = AccentScheme.fill(t, night)
            val tone = com.google.android.material.color.utilities.Hct.fromInt(f).tone
            fun acc(x: Double) = t.accent.getHct(x.coerceIn(0.0, 100.0)).toInt()
            val wash = TonalPalette.fromHueAndChroma(t.hue, minOf(t.chroma, if (night) 9.0 else 12.0))
            fun w(x: Double) = wash.getHct(x).toInt()
            // a barely visible top light keeps large flats of colour alive
            val vivid = Fill(acc(tone + 3.5), acc(tone - 2.5))
            val enter = Fill(acc(tone - 4.0), acc(tone - 10.0))
            return if (!night) Dyn(
                bg = w(89.0), key = Fill(Color.WHITE), text = t.neutral.getHct(9.0).toInt(), hint = w(48.0),
                fn = if (soft) Fill(t.soft.getHct(78.5).toInt()) else vivid,
                fnText = if (soft) t.accent.getHct(18.0).toInt() else onF,
                action = if (soft) vivid else enter, actionText = onF,
                accent = f, onAccent = onF,
                popup = Color.WHITE, card = Color.WHITE
            ) else Dyn(
                bg = w(13.0), key = Fill(w(2.5)), text = t.neutral.getHct(96.0).toInt(), hint = w(66.0),
                fn = if (soft) Fill(t.soft.getHct(27.0).toInt()) else vivid,
                fnText = if (soft) t.accent.getHct(90.0).toInt() else onF,
                action = if (soft) vivid else enter, actionText = onF,
                accent = if (tone >= 66) f else acc(tone + 8), onAccent = onF,
                popup = w(24.0), card = w(5.5)
            )
        }
    }
}
