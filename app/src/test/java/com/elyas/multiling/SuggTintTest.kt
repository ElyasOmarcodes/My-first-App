package com.elyas.multiling

import androidx.core.graphics.ColorUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SuggTintTest {
    @Test fun colourFollowsTheFit() {
        assertEquals(1f, SuggTint.match(-3f, -3f, true))
        val m = listOf(0f, 1f, 2f, 4f, 6f).map { SuggTint.match(-3f - it, -3f, false) }
        assertEquals(m.sortedDescending(), m)
        assertTrue(m[0] < 1f && m[3] > 0f)
        assertEquals("a poor fit is plain text", 0f, m[4])
    }

    @Test fun everyThemeShowsTheBestWord() {
        val app = RuntimeEnvironment.getApplication()
        for (id in app.resources.getStringArray(R.array.theme_values)) for (night in listOf(false, true)) for (c in AppColor.PRESETS) {
            val look = KbLook.from(MapPrefs(ThemePresets.read(app, id)), night, c.seed)
            val best = SuggTint.color(look, 1f); val bg = look.bg or (0xFF shl 24)
            assertTrue("$id $night ${c.id}: readable", ColorUtils.calculateContrast(best, bg) >= 3.0)
            assertTrue("$id $night ${c.id}: coloured", best != look.text)
            assertEquals(look.text, SuggTint.color(look, 0f))
        }
    }
}
