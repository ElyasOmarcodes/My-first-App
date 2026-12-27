package com.elyas.multiling

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.drawable.DrawableCompat
import androidx.preference.Preference
import androidx.preference.PreferenceGroup

/**
 * Gives every settings row an icon that says what it does, on a soft tile of
 * its own colour — the same tonal style as the main settings tab, so moving
 * into a sub-screen does not drop into a plain list.
 *
 * Icons are matched by preference key, so the XML files stay free of them
 * and one table keeps the visual language consistent.
 */
object PrefIcons {

    /** key → icon, tone. Colours follow meaning: size cyan/blue, text teal,
     *  learning violet, sound teal, danger rose, files amber. */
    private val MAP: Map<String, Pair<Int, Ui.Tone>> = mapOf(
        // typing
        "suggestion_bar" to (R.drawable.ic_m_short_text to Ui.Tone.BLUE),
        "suggestions" to (R.drawable.ic_m_bulb to Ui.Tone.AMBER),
        "autocorrect" to (R.drawable.ic_m_spellcheck to Ui.Tone.GREEN),
        "seed_dict" to (R.drawable.ic_m_book to Ui.Tone.BLUE),
        "bigrams" to (R.drawable.ic_m_next to Ui.Tone.INDIGO),
        "learn_words" to (R.drawable.ic_m_school to Ui.Tone.VIOLET),
        "learned_words" to (R.drawable.ic_m_list to Ui.Tone.TEAL),
        "double_space" to (R.drawable.ic_m_space to Ui.Tone.CYAN),
        "autocaps" to (R.drawable.ic_m_title to Ui.Tone.PINK),
        "longpress" to (R.drawable.ic_m_touch to Ui.Tone.ORANGE),
        "clip_suggest" to (R.drawable.ic_m_paste to Ui.Tone.ROSE),
        "clip_max" to (R.drawable.ic_m_list to Ui.Tone.VIOLET),
        "clip_wipe" to (R.drawable.ic_m_sweep to Ui.Tone.ROSE),
        "mail_suggest" to (R.drawable.ic_m_at to Ui.Tone.BLUE),
        "mail_saved" to (R.drawable.ic_m_list to Ui.Tone.TEAL),
        "autofill_bar" to (R.drawable.ic_m_shield to Ui.Tone.GREEN),
        "one_hand" to (R.drawable.ic_m_phone to Ui.Tone.TEAL),
        "one_hand_width" to (R.drawable.ic_m_swap to Ui.Tone.BLUE),
        "speak_keys" to (R.drawable.ic_m_volume to Ui.Tone.ORANGE),
        "screen_reader" to (R.drawable.ic_m_person to Ui.Tone.GREEN),
        // languages
        "languages" to (R.drawable.ic_m_translate to Ui.Tone.BLUE),
        "space_swipe" to (R.drawable.ic_m_swap to Ui.Tone.TEAL),
        // control
        "hold_lesson" to (R.drawable.ic_m_touch to Ui.Tone.PINK),
        "arrows" to (R.drawable.ic_m_arrows to Ui.Tone.INDIGO),
        "arrow_height" to (R.drawable.ic_m_height to Ui.Tone.VIOLET),
        // feedback
        "vibrate" to (R.drawable.ic_m_vibration to Ui.Tone.VIOLET),
        "vibrate_ms" to (R.drawable.ic_m_timer to Ui.Tone.INDIGO),
        "sound" to (R.drawable.ic_m_volume to Ui.Tone.TEAL),
        "sound_type" to (R.drawable.ic_m_music to Ui.Tone.CYAN),
        "sound_vol" to (R.drawable.ic_m_volume to Ui.Tone.BLUE),
        // shortcuts
        "autotext_on" to (R.drawable.ic_m_snippet to Ui.Tone.VIOLET),
        "autotext_manage" to (R.drawable.ic_m_edit to Ui.Tone.BLUE),
        "autotext_import" to (R.drawable.ic_m_download to Ui.Tone.TEAL),
        "autotext_export" to (R.drawable.ic_m_upload to Ui.Tone.AMBER),
        // backup
        "settings_export" to (R.drawable.ic_m_upload to Ui.Tone.BLUE),
        "settings_import" to (R.drawable.ic_m_download to Ui.Tone.TEAL),
        "settings_reset" to (R.drawable.ic_m_restore to Ui.Tone.ROSE),
        "dict_import" to (R.drawable.ic_m_download to Ui.Tone.GREEN),
        "dict_export" to (R.drawable.ic_m_upload to Ui.Tone.AMBER),
        "clean_typos" to (R.drawable.ic_m_magic to Ui.Tone.ORANGE),
        "clear_learned" to (R.drawable.ic_m_sweep to Ui.Tone.ROSE)
    )

    /** Walk the screen and give each row its tile. */
    fun apply(group: PreferenceGroup) {
        for (i in 0 until group.preferenceCount) {
            val p = group.getPreference(i)
            if (p is PreferenceGroup) {
                apply(p)
                continue
            }
            val k = p.key ?: continue
            val (icon, tone) = MAP[k] ?: continue
            tile(p.context, icon, tone)?.let { p.icon = it }
        }
    }

    /** A 40dp rounded tile in the tone's container colour with the icon
     *  centred in its accent colour. */
    fun tile(c: Context, icon: Int, tone: Ui.Tone): Drawable? {
        val glyph = AppCompatResources.getDrawable(c, icon)?.mutate() ?: return null
        DrawableCompat.setTint(glyph, Ui.fg(c, tone))
        val size = Ui.dp(c, 36f)
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = Ui.dp(c, 13f).toFloat()
            setColor(Ui.bg(c, tone))
            setSize(size, size)
        }
        val pad = Ui.dp(c, 7.5f)
        val inset = InsetDrawable(glyph, pad)
        return LayerDrawable(arrayOf(bg, inset)).apply {
            setBounds(0, 0, size, size)
        }
    }
}
