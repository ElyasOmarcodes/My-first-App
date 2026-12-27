package com.elyas.multiling

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.google.android.material.color.AccentLoader
import com.google.android.material.color.utilities.Hct
import kotlin.math.abs
import kotlin.math.min

/**
 * The app's primary colour: ten presets or any colour at all. Every screen
 * is themed from it, and so is the dynamic keyboard theme.
 */
object AppColor {
    const val PREF = "app_color"
    const val PREF_CUSTOM = "app_color_custom"
    const val CUSTOM = "custom"
    const val DEFAULT = "violet"

    class Preset(val id: String, val seed: Int, val title: Int, val overlay: Int)

    val PRESETS = listOf(
        Preset("violet", 0xFF6B50F2.toInt(), R.string.accent_violet, 0),
        Preset("indigo", 0xFF4353E0.toInt(), R.string.accent_indigo, R.style.ThemeOverlay_Hk_Accent_Indigo),
        Preset("blue", 0xFF1D74F2.toInt(), R.string.accent_blue, R.style.ThemeOverlay_Hk_Accent_Blue),
        Preset("sky", 0xFF0A93D1.toInt(), R.string.accent_sky, R.style.ThemeOverlay_Hk_Accent_Sky),
        Preset("teal", 0xFF0C9A88.toInt(), R.string.accent_teal, R.style.ThemeOverlay_Hk_Accent_Teal),
        Preset("green", 0xFF23A05A.toInt(), R.string.accent_green, R.style.ThemeOverlay_Hk_Accent_Green),
        Preset("amber", 0xFFFFB300.toInt(), R.string.accent_amber, R.style.ThemeOverlay_Hk_Accent_Amber),
        Preset("orange", 0xFFF26A1B.toInt(), R.string.accent_orange, R.style.ThemeOverlay_Hk_Accent_Orange),
        Preset("red", 0xFFE53950.toInt(), R.string.accent_red, R.style.ThemeOverlay_Hk_Accent_Red),
        Preset("pink", 0xFFE0338C.toInt(), R.string.accent_pink, R.style.ThemeOverlay_Hk_Accent_Pink)
    )

    private fun prefs(c: Context) = PreferenceManager.getDefaultSharedPreferences(c)

    fun current(c: Context): String = prefs(c).getString(PREF, DEFAULT) ?: DEFAULT

    /** The chosen colour itself. */
    fun seed(c: Context): Int = seed(prefs(c))

    fun seed(p: android.content.SharedPreferences): Int {
        val id = p.getString(PREF, DEFAULT) ?: DEFAULT
        if (id == CUSTOM) return p.getInt(PREF_CUSTOM, PRESETS[0].seed) or (0xFF shl 24)
        return (PRESETS.firstOrNull { it.id == id } ?: PRESETS[0]).seed
    }

    fun setPreset(c: Context, id: String) = prefs(c).edit().putString(PREF, id).apply()

    fun setCustom(c: Context, color: Int) {
        prefs(c).edit().putString(PREF, CUSTOM).putInt(PREF_CUSTOM, color or (0xFF shl 24)).apply()
    }

    /** What a screen was painted with; differs once the choice has changed. */
    fun signature(c: Context): String =
        if (current(c) == CUSTOM) "#%08X".format(seed(c)) else current(c)

    fun canUseAny(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Colour the screen. Call after super.onCreate, before any view. */
    fun apply(a: Activity) {
        val id = current(a)
        if (id == CUSTOM) {
            val seed = seed(a)
            if (canUseAny() && load(a, seed)) {
                a.theme.applyStyle(R.style.ThemeOverlay_Hk_Accent_Custom, true)
                return
            }
            // before Android 11 colours cannot be replaced at run time: the
            // app takes the nearest preset, the keyboard the exact colour
            nearest(seed).overlay.let { if (it != 0) a.theme.applyStyle(it, true) }
            return
        }
        val o = PRESETS.firstOrNull { it.id == id }?.overlay ?: 0
        if (o != 0) a.theme.applyStyle(o, true)
    }

    private fun load(c: Context, seed: Int): Boolean = try {
        val map = HashMap<Int, Int>()
        AccentScheme.roles(seed, false).values.forEachIndexed { i, v -> map[AccentIds.DAY[i]] = v }
        AccentScheme.roles(seed, true).values.forEachIndexed { i, v -> map[AccentIds.NIGHT[i]] = v }
        canUseAny() && AccentLoader.load(c, map)
    } catch (_: Throwable) {
        false
    }

    @SuppressLint("RestrictedApi")
    private fun nearest(seed: Int): Preset {
        val h = Hct.fromInt(seed).hue
        return PRESETS.minByOrNull {
            val d = abs(Hct.fromInt(it.seed).hue - h)
            min(d, 360 - d)
        } ?: PRESETS[0]
    }
}

/**
 * Every screen of the app: speaks the chosen language, wears the chosen
 * colour, and is rebuilt when either changed while it was in the back.
 */
abstract class HkActivity : AppCompatActivity() {
    private var painted = ""

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        painted = AppColor.signature(this)
        AppColor.apply(this)
    }

    override fun onStart() {
        super.onStart()
        if (painted != AppColor.signature(this)) recreate()
    }
}
