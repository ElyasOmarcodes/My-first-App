package com.elyas.multiling

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.preference.PreferenceManager
import org.robolectric.RuntimeEnvironment
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Draws the app's screens on the JVM. Run with -Pshots=<dir> to keep the
 * pictures, and -PshotNames=a,b to draw only some of them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val dir = System.getProperty("shots").orEmpty()
    private val only = System.getProperty("shotNames").orEmpty().split(',').filter { it.isNotBlank() }
    private fun wanted(n: String) = only.isEmpty() || only.any { n.startsWith(it) }

    private fun prefs(vararg kv: Pair<String, Any>) {
        val e = PreferenceManager.getDefaultSharedPreferences(app).edit().clear()
        e.putString("app_lang", "ps").putBoolean("app_lang_chosen", true).putBoolean("intro_done", true)
        for ((k, v) in kv) when (v) {
            is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is String -> e.putString(k, v)
        }
        e.commit()
        AppLook.apply(app)
    }

    private fun idle(ms: Long = 1200) =
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    private fun save(name: String, v: View) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        if (dir.isNotEmpty()) {
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun <T : Activity> screen(name: String, c: Class<T>, i: android.content.Intent? = null, act: (T) -> Unit = {}) {
        if (!wanted(name)) return
        val ctl = if (i != null) Robolectric.buildActivity(c, i) else Robolectric.buildActivity(c)
        val a = ctl.setup().get()
        idle(); act(a); idle()
        save(name, a.window.decorView)
        ctl.pause().stop().destroy()
    }

    @Test fun main() {
        prefs()
        screen("main_home", MainActivity::class.java)
        screen("main_settings", MainActivity::class.java, MainActivity.intent(app, MainActivity.TAB_SETTINGS))
        for (n in listOf("clipboard", "typing", "control"))
            screen("set_$n", SettingsActivity::class.java, SettingsActivity.intent(app, n))
    }

    private val tools = listOf(DesignStudioActivity.THEMES, DesignStudioActivity.COLOURS,
        DesignStudioActivity.SHAPE, DesignStudioActivity.SIZE, DesignStudioActivity.TEXT)

    private fun studio(name: String) {
        for (t in tools) screen("${name}_$t", DesignStudioActivity::class.java, DesignStudioActivity.intent(app, t))
    }

    @Test fun pickers() {
        if (!wanted("picker")) return
        prefs("color_recent" to "FF336699,FFE0338C,FF23A05A")
        for ((name, alpha) in listOf("picker" to false, "picker_alpha" to true)) {
            val a = Robolectric.buildActivity(DesignStudioActivity::class.java, DesignStudioActivity.intent(app, DesignStudioActivity.COLOURS)).setup().get()
            idle()
            val d = ColorSheet.show(a, app.getString(R.string.part_letters), 0xCCE0338C.toInt(), alpha, onLive = {}) {}
            idle()
            save(name, d.window!!.decorView)
            d.dismiss(); a.finish()
        }
    }

    @Test fun studioDay() { dynamicPrefs(); studio("studio_day") }

    @Test @Config(qualifiers = "+night") fun studioNight() { dynamicPrefs("app_color" to "teal"); studio("studio_night") }

    @Test @Config(qualifiers = "+land") fun studioLand() { prefs(); ThemePresets.bootstrap(app); studio("studio_land") }

    @Test fun mainNight() { prefs("app_color" to "orange"); screen("mainc_settings", MainActivity::class.java, MainActivity.intent(app, MainActivity.TAB_SETTINGS)) }

    /** The lesson about holding a key, moment by moment. */
    @Test fun holdTour() {
        if (!wanted("hold")) return
        val d = app.resources.displayMetrics.density
        for ((name, look) in listOf("dark" to arrayOf<Pair<String, Any>>("theme" to "dark"), "dyn" to arrayOf<Pair<String, Any>>("theme" to KbLook.DYNAMIC, "app_color" to "teal"))) {
            prefs(*look)
            val v = HoldTourView(app, KbLook.from(app, PreferenceManager.getDefaultSharedPreferences(app)))
            v.layout(0, 0, (379 * d).toInt(), (330 * d).toInt())
            for (t in listOf(600L, 1250L, 1950L, 2480L, 4600L, 8600L)) { v.at = t; save("hold_${name}_${t.toString().padStart(5, '0')}", v) }
        }
        prefs()
        screen("hold_page", IntroActivity::class.java)
        prefs("app_lang" to "en")
        screen("hold_page_en", IntroActivity::class.java)
    }

    // ----------------------------------------------------------- keyboard
    private class Kb(val ime: MultilingIME, val view: View, val text: android.widget.EditText)

    private fun keyboard(): Kb {
        val ime = Robolectric.buildService(MultilingIME::class.java).create().get()
        val v = ime.onCreateInputView()
        val et = android.widget.EditText(app)
        val info = android.view.inputmethod.EditorInfo()
        info.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        val ic = object : android.view.inputmethod.BaseInputConnection(et, true) {}
        org.robolectric.util.ReflectionHelpers.setField(android.inputmethodservice.InputMethodService::class.java, ime, "mStartedInputConnection", ic)
        ime.onStartInput(info, false)
        ime.onStartInputView(info, false)
        return Kb(ime, v, et)
    }

    private fun place(k: Kb) {
        val w = app.resources.displayMetrics.widthPixels
        repeat(2) {
            k.view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            k.view.layout(0, 0, k.view.measuredWidth, k.view.measuredHeight)
            idle(400)
        }
    }

    /** One keyboard, several pages: each step names a picture and a key. */
    private fun kb(name: String, vararg steps: Pair<String, (Kb) -> Unit>, wait: Long = 0) {
        val mine = steps.filter { wanted("${name}_${it.first}") }
        if (mine.isEmpty()) return
        val k = keyboard()
        place(k)
        for ((n, act) in mine) {
            act(k)
            if (wait > 0) Thread.sleep(wait)
            idle(600); place(k)
            save("${name}_$n", k.view)
        }
        k.ime.onDestroy()
    }

    private fun code(c: Int): (Kb) -> Unit = { it.ime.onSpecial(c) }

    private fun clips() {
        val s = ClipboardStore(app)
        for (t in listOf("سبا سهار نهه بجې په دفتر کې سره وینو", "https://example.com/keyflux", "info@example.com",
            "مننه! ستاسو پیغام مې ترلاسه کړ. ژر به درته ځواب درکړم، که کومه بله پوښتنه لرئ راته ولیکئ.",
            "0700 123 456", "کابل، کندهار، هرات، ننګرهار", "Meeting at 10:30, room 4")) s.add(t)
        s.togglePin(s.recent()[3])
    }

    private fun dynamicPrefs(vararg kv: Pair<String, Any>) {
        prefs(*kv)
        ThemePresets.apply(app, KbLook.DYNAMIC)
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString("theme", KbLook.DYNAMIC)
            .putBoolean("preset_init", true).commit()
    }

    private fun pages(name: String) = kb(name,
        "keys" to {}, "emoji" to code(Keys.EMOJI), "kaomoji" to code(Keys.KAOMOJI),
        "clip" to code(Keys.CLIPBOARD), "num" to code(Keys.NUMPAD), "edit" to code(Keys.EDIT_PANEL), "sym" to code(Keys.SYM))

    @Test fun dynDay() { dynamicPrefs(); clips(); pages("dyn_day") }

    @Test @Config(qualifiers = "+night") fun dynNight() { dynamicPrefs("app_color" to "teal"); clips(); pages("dyn_night") }

    /** The help cards of the control page, each at three moments. */
    @Test fun helpCards() {
        if (!wanted("help_cards")) return
        dynamicPrefs()
        val c = android.view.ContextThemeWrapper(AppLocale.wrap(app), androidx.appcompat.R.style.Theme_AppCompat_DayNight)
        val look = KbLook.from(c, PreferenceManager.getDefaultSharedPreferences(app))
        for ((n, code) in listOf("home" to Keys.HOME, "end" to Keys.END, "tab" to Keys.TAB, "esc" to Keys.ESC, "select" to Keys.SHIFT,
            "all" to Keys.SELECT_ALL, "copy" to Keys.COPY, "cut" to Keys.CUT, "paste" to Keys.PASTE, "undo" to Keys.UNDO, "redo" to Keys.REDO)) {
            val v = KeyHelp.card(c, look, code, 120f) {} as android.widget.LinearLayout
            val demo = v.getChildAt(1) as KeyHelp.DemoView
            val steps = KeyHelp.demo(c, code)!!.steps
            v.measure(View.MeasureSpec.makeMeasureSpec(890, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, 0))
            v.layout(0, 0, v.measuredWidth, v.measuredHeight)
            val last = steps.dropLast(1).sumOf { it.ms }
            for ((i, t) in listOf(400, last + 230, last + 1500).withIndex()) { demo.at = t.toLong(); save("help_${n}_$i", v) }
        }
    }

    /** The strip while typing: (language, typed letters). */
    private fun strips(name: String) = kb(name, *listOf("پوهنتن", "کتاب", "وروت").mapIndexed { i, w ->
        "$i" to { k: Kb ->
            repeat(12) { k.ime.onSpecial(Keys.DELETE) }
            for (c in w) k.ime.onChar(c.toString())
        }
    }.toTypedArray(), wait = 2500)

    @Test fun stripDay() { dynamicPrefs("app_color" to "amber"); strips("strip_day") }
    @Test @Config(qualifiers = "+night") fun stripNight() { dynamicPrefs(); strips("strip_night") }
    @Test fun stripClassic() { prefs(); ThemePresets.bootstrap(app); strips("strip_classic") }

    /** The three kinds of chip on the strip, in three themes. */
    @Test fun chips() {
        if (!wanted("chip_")) return
        dynamicPrefs()
        for (m in listOf("ali.khan@example.com", "ali.ahmadi@example.org")) EmailStore(app).use(m, true)
        Thread.sleep(200)
        for ((th, tag) in listOf("p_dynamic" to "a", "dark" to "b", "light" to "c")) {
            PreferenceManager.getDefaultSharedPreferences(app).edit().putString("theme", th).commit()
            fun copy(t: String): (Kb) -> Unit = { k ->
                ClipboardStore(app).add(t); Thread.sleep(150)
                org.robolectric.util.ReflectionHelpers.setField(k.ime, "clipStore", null)
                org.robolectric.util.ReflectionHelpers.callInstanceMethod<Unit>(k.ime, "updateSuggestions")
            }
            kb("chip_$tag", "code" to copy("10728"), "link" to copy("https://www.example.com/news/1405"),
                "text" to copy("سلام وروره، زه به سبا ته د ماسپښین په درېیو بجو درشم"),
                "mail" to { k -> for (c in "ali@") k.ime.onChar(c.toString()) })
        }
    }

    @Test fun newThings() {
        if (!wanted("new_")) return
        dynamicPrefs()
        val st = EmailStore(app); for (m in listOf("ali.khan@example.com", "info@example.org", "sara22@gmail.com")) st.use(m, true)
        java.util.concurrent.TimeUnit.MILLISECONDS.sleep(200)
        kb("new", "edit_letters" to code(Keys.EDIT_PANEL),
            "edit_sym" to { k -> k.ime.onSpecial(Keys.ABC); k.ime.onSpecial(Keys.SYM); k.ime.onSpecial(Keys.EDIT_PANEL) },
            "clip_edit" to code(Keys.CLIPBOARD),
            "right" to { k -> k.ime.onSpecial(Keys.ABC); k.ime.onSpecial(Keys.ABC); k.ime.onSpecial(Keys.ABC); k.ime.onSpecial(Keys.HAND_RIGHT) },
            "left_mail" to { k -> k.ime.onSpecial(Keys.HAND_LEFT); for (c in "ali@") k.ime.onChar(c.toString()) },
            "left_emoji" to code(Keys.EMOJI))
        PreferenceManager.getDefaultSharedPreferences(app).edit().putString("one_hand", "off").commit()
        kb("new_menu", "grid" to { k ->
            k.ime.onSymLongPress()
            val kv = org.robolectric.util.ReflectionHelpers.getField<KeyboardView>(k.ime, "keyboardView")
            val pop = org.robolectric.util.ReflectionHelpers.getField<android.widget.PopupWindow>(kv, "gridPopup")
            val v = pop.contentView
            v.measure(View.MeasureSpec.makeMeasureSpec(pop.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(pop.height, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, pop.width, pop.height); save("new_menu", v)
        })
        for (n in listOf("typing", "control", "feedback")) screen("new_set_$n", SettingsActivity::class.java, SettingsActivity.intent(app, n)) { a ->
            val l = a.findViewById<androidx.recyclerview.widget.RecyclerView>(androidx.preference.R.id.recycler_view)
            l.layoutAnimation = null
            for (i in 0 until l.childCount) l.getChildAt(i).clearAnimation()
        }
    }

    @Test fun dynColours() {
        for (c in AppColor.PRESETS) { dynamicPrefs("app_color" to c.id); kb("col_${c.id}", "keys" to {}) }
    }

    @Test fun classic() {
        prefs(); ThemePresets.bootstrap(app); clips(); pages("classic")
    }
}
