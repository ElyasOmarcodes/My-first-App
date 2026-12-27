package com.elyas.multiling

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.preference.PreferenceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** The studio does what its buttons say, and undo takes it back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
class StudioTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val p get() = PreferenceManager.getDefaultSharedPreferences(app)

    @Before fun start() {
        p.edit().clear().putString("app_lang", "en").putBoolean("app_lang_chosen", true).commit()
        ThemePresets.bootstrap(app)
    }

    private fun idle() = Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(1500, TimeUnit.MILLISECONDS)

    private fun all(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(all(v.getChildAt(i)))
    }

    private fun open(tool: String) = Robolectric.buildActivity(DesignStudioActivity::class.java, DesignStudioActivity.intent(app, tool)).setup().get().also { idle() }

    private fun DesignStudioActivity.tap(label: String) {
        val v = all(window.decorView).firstOrNull { it.contentDescription == label && it.isClickable }
            ?: all(window.decorView).filterIsInstance<android.widget.TextView>().firstOrNull { it.text.toString() == label && it.isClickable }
            ?: error("no “$label”")
        v.performClick(); idle()
    }

    private fun looks() = p.all.filterKeys { it in ThemePresets.VISUAL_KEYS + ThemePresets.SAVED_TOO }

    @Test fun choosingAThemeAndUndo() {
        val a = open(DesignStudioActivity.THEMES)
        val before = looks()
        val names = app.resources.getStringArray(R.array.theme_names)
        val ids = app.resources.getStringArray(R.array.theme_values)
        assertEquals("the dynamic theme is second", KbLook.DYNAMIC, ids[1])
        for (i in ids.indices) {
            a.tap(names[i].removeSuffix("✦").trim())
            assertEquals(ids[i], p.getString("theme", null))
        }
        a.tap("Dark".takeIf { "Dark" in names } ?: names.last().removeSuffix("✦").trim())
        repeat(ids.size + 1) { a.tap(app.getString(R.string.studio_undo)) }
        assertEquals(before, looks())
        a.tap(app.getString(R.string.studio_redo))
        assertNotEquals(before, looks())
    }

    @Test fun coloursStickOnEveryTheme() {
        for (id in listOf("p_multiling", KbLook.DYNAMIC, "light", "dark")) {
            ThemePresets.choose(app, id)
            val own = KbLook.from(p, false, AppColor.seed(p))
            val a = open(DesignStudioActivity.COLOURS)
            a.tap(app.getString(R.string.fill_two))
            val two = KbLook.from(p, false, AppColor.seed(p))
            assertNotEquals("$id: a gradient has two colours", two.key.c1, two.key.c2)
            assertEquals("$id: other parts keep their colour", own.bg, two.bg)
            assertEquals("$id: other parts keep their colour", own.fn.c1, two.fn.c1)
            a.tap(app.getString(R.string.fill_one))
            val one = KbLook.from(p, false, AppColor.seed(p))
            assertEquals("$id: one colour again", two.key.c1, one.key.c1)
            assertFalse("$id: no gradient left", KbLook.gradientOn(p, "col_key"))
            a.finish()
        }
    }

    @Test fun savedThemesComeBack() {
        ThemePresets.choose(app, KbLook.DYNAMIC)
        p.edit().putInt("corner_radius", 21).putBoolean("col_custom", true).putInt("col_bg", 0xFF102030.toInt()).commit()
        val mine = UserThemes.current(app)
        val id = UserThemes.save(app, "Mine\tone", mine)
        ThemePresets.choose(app, "p_multiling")
        assertNotEquals(mine, UserThemes.current(app))
        val t = UserThemes.list(app).single { it.id == id }
        assertEquals("Mine one", t.name)
        UserThemes.apply(app, t.values, id)
        assertEquals(mine, UserThemes.current(app))
        UserThemes.delete(app, id)
        assertTrue(UserThemes.list(app).isEmpty())
    }

    @Test fun aThemeFileOnlyChangesLooks() {
        p.edit().putBoolean("learn_words", true).commit()
        UserThemes.apply(app, ThemeText.parse("learn_words\tb\tfalse\ncorner_radius\ti\t9\nkey_gap\ti\tx\njunk"), null)
        assertTrue(p.getBoolean("learn_words", false))
        assertEquals(9, p.getInt("corner_radius", 0))
        assertFalse(p.contains("key_gap"))
    }

    @Test fun anyAppColour() {
        val a = open(DesignStudioActivity.THEMES)
        AppColor.setCustom(app, 0xFF336699.toInt())
        assertEquals(0xFF336699.toInt(), AppColor.seed(app))
        assertEquals(0xFF336699.toInt(), ColorSheet.parse("#336699", false))
        assertEquals(0x80336699.toInt(), ColorSheet.parse("80336699", true))
        assertEquals(null, ColorSheet.parse("80336699", false))
        assertEquals(null, ColorSheet.parse("zz", true))
        a.finish()
    }
}
