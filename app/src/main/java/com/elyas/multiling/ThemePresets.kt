package com.elyas.multiling

import android.content.Context
import androidx.preference.PreferenceManager

/**
 * Built-in theme presets: theme.txt files bundled in assets/themes.
 * Preset values in the theme picker start with "p_" (e.g. "p_multiling");
 * picking one applies its preference values. The plain built-in themes
 * (dark/light/black/blue/green) stay as before.
 */
object ThemePresets {

    const val DEFAULT = "p_multiling"

    /** Every preference a theme.txt may set — cleared before a preset is
     *  applied so presets always look the same, whatever was set before. */
    val VISUAL_KEYS = setOf(
        "col_custom", "col_bg",
        "col_key", "col_key_grad_on", "col_key_grad",
        "col_key_mode", "col_key_grad_style", "col_key_grad_dir",
        "col_special", "col_special_grad_on", "col_special_grad",
        "col_special_mode", "col_special_grad_style", "col_special_grad_dir",
        "col_text", "col_hint", "key_border", "hints", "preview",
        "key_height", "land_height_pct", "font_scale", "hint_scale",
        "corner_radius", "key_gap", "bottom_gap", "sugg_font", "arrow_height",
        "col_fn_text", "col_accent", "col_enter", "col_stroke", "stroke_w", "key_shadow", "dyn_tone"
    )

    /** The colours among them. */
    val COLOR_KEYS = VISUAL_KEYS.filter { it.startsWith("col_") }.toSet()

    /** What a saved theme carries besides [VISUAL_KEYS]. */
    val SAVED_TOO = setOf("theme", "key_font_vazir")

    /** The values a bundled theme sets; a plain one sets only its name. */
    fun read(c: Context, value: String): Map<String, Any> {
        if (!isPreset(value)) return mapOf("theme" to value)
        return try {
            ThemeText.parse(c.assets.open("themes/${value.removePrefix("p_")}.txt").bufferedReader().readText()) + ("theme" to value)
        } catch (_: Exception) {
            mapOf("theme" to value)
        }
    }

    /**
     * Switch to a bundled theme. The ones with a file bring their sizes too;
     * the plain ones only change colours.
     */
    fun choose(c: Context, value: String) {
        val p = PreferenceManager.getDefaultSharedPreferences(c)
        if (isPreset(value)) apply(c, value)
        else {
            val e = p.edit()
            for (k in COLOR_KEYS) e.remove(k)
            e.apply()
        }
        p.edit().putString("theme", value).remove(UserThemes.PREF).apply()
    }

    fun isPreset(value: String?): Boolean = value != null && value.startsWith("p_")

    /** Apply assets/themes/<id>.txt into the default preferences. */
    fun apply(context: Context, value: String): Boolean {
        val m = read(context, value)
        if (m.size < 2) return false
        val e = PreferenceManager.getDefaultSharedPreferences(context).edit()
        for (k in VISUAL_KEYS) e.remove(k)
        for ((k, v) in m) {
            if (k == "theme") continue // the picker keeps the preset id
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is String -> e.putString(k, v)
            }
        }
        e.apply()
        return true
    }

    /** First run: make the MultiLing preset the factory default without
     *  touching an existing user's setup. */
    fun bootstrap(context: Context) {
        val p = PreferenceManager.getDefaultSharedPreferences(context)
        // 1.4.0 gave the dynamic theme wide gaps and very round keys; whoever
        // still has exactly those gets the new measures, once
        if (!p.getBoolean("dynamic_fit", false)) {
            val e = p.edit().putBoolean("dynamic_fit", true)
            if (p.getString("theme", null) == KbLook.DYNAMIC && p.getInt("key_gap", 0) == 3 && p.getInt("corner_radius", 0) == 10)
                e.putInt("key_gap", 1).putInt("corner_radius", 3)
            e.apply()
        }
        if (p.getBoolean("preset_init", false)) return
        p.edit().putBoolean("preset_init", true).apply()
        if (!p.contains("col_custom") && !p.contains("theme")) {
            if (apply(context, DEFAULT)) {
                p.edit().putString("theme", DEFAULT).apply()
            }
        }
    }
}
