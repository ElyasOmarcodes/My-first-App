package com.elyas.multiling

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.preference.PreferenceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Fifteen keys a second: nothing may stay lit behind the finger. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
class FastTypingTest {
    private val typed = StringBuilder()
    private val codes = ArrayList<Int>()
    private lateinit var kv: KeyboardView
    private lateinit var boxes: List<SpatialModel.KeyBox>

    private fun start() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        kv = KeyboardView(a)
        kv.listener = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader,
            arrayOf(KeyboardView.Listener::class.java)) { _, m, args ->
            if (m.name == "onChar") typed.append(args[0])
            if (m.name == "onSpecial") codes.add(args[0] as Int)
            null
        } as KeyboardView.Listener
        val rows = Layouts.PASHTO.rows
        kv.setKeyboard(rows, rows.map { r -> r.map { it.label } })
        kv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, 0))
        kv.layout(0, 0, kv.measuredWidth, kv.measuredHeight)
        boxes = kv.letterKeyBoxes()
    }

    private fun pass(ms: Long) = SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + ms).let { }
    private fun picture() = Bitmap.createBitmap(kv.width, kv.height, Bitmap.Config.ARGB_8888).also { kv.draw(Canvas(it)) }

    private fun lit(rest: Bitmap): Int {
        val now = picture()
        // a spot in the key's lower corner, clear of the letter and the hint
        return boxes.count { b ->
            val x = (b.cx - b.hw * 0.7f).toInt(); val y = (b.cy + b.hh * 0.8f).toInt()
            now.getPixel(x, y) != rest.getPixel(x, y)
        }
    }

    private fun send(action: Int, vararg p: Pair<Int, SpatialModel.KeyBox>, index: Int = 0) {
        val props = p.map { MotionEvent.PointerProperties().apply { id = it.first } }.toTypedArray()
        val at = p.map { MotionEvent.PointerCoords().apply { x = it.second.cx; y = it.second.cy } }.toTypedArray()
        val t = SystemClock.uptimeMillis()
        kv.onTouchEvent(MotionEvent.obtain(t, t, action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), p.size, props, at, 0, 0, 1f, 1f, 0, 0, 0, 0))
    }

    @Test fun noKeyStaysLit() {
        start()
        val rest = picture()
        for (b in boxes.take(15)) {
            send(MotionEvent.ACTION_DOWN, 0 to b)
            assertEquals("only the key under the finger", 1, lit(rest))
            pass(40)
            send(MotionEvent.ACTION_UP, 0 to b)
            assertEquals("off as soon as the finger leaves", 0, lit(rest))
            pass(27)
        }
        assertEquals(boxes.take(15).map { it.ch }.joinToString(""), typed.toString())
    }

    @Test fun twoThumbsOverlap() {
        start()
        val rest = picture()
        val (a, b) = boxes
        send(MotionEvent.ACTION_DOWN, 0 to a); pass(50)
        send(MotionEvent.ACTION_POINTER_DOWN, 0 to a, 1 to b, index = 1)
        assertEquals("the light moves to the new key", 1, lit(rest))
        send(MotionEvent.ACTION_POINTER_UP, 0 to a, 1 to b, index = 0)
        assertEquals("lifting the old finger leaves the new key alone", 1, lit(rest))
        pass(40)
        send(MotionEvent.ACTION_UP, 1 to b)
        assertEquals(0, lit(rest))
        assertEquals("${a.ch}${b.ch}", typed.toString())
    }

    /** Holding a control key explains it and does nothing else. */
    @Test fun controlKeysExplainThemselves() {
        start()
        val rows = Layouts.editPanel(kv.context)
        kv.helpMode = true
        kv.setKeyboard(rows, rows.map { r -> r.map { it.label } })
        val h = kv.height / 3f; val w = kv.width / 5f
        fun key(row: Int, col: Int) = SpatialModel.KeyBox('x', w * (col + 0.5f), h * (row + 0.5f), 1f, 1f)
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        fun hold(b: SpatialModel.KeyBox, ms: Long) {
            send(MotionEvent.ACTION_DOWN, 0 to b)
            looper.idleFor(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
            send(MotionEvent.ACTION_UP, 0 to b)
        }
        fun open() = org.robolectric.util.ReflectionHelpers.getField<Any?>(kv, "helpPopup") != null
        hold(key(1, 0), 300)
        assertEquals("a slow tap still works", listOf(Keys.TAB), codes)
        hold(key(2, 1), 700)
        assertTrue("the card opens and stays", open())
        assertEquals("the key itself did nothing", listOf(Keys.TAB), codes)
        hold(key(0, 0), 50)
        assertTrue("any tap closes it", !open())
        assertEquals("that tap does nothing else", listOf(Keys.TAB), codes)
        for ((r, c) in listOf(0 to 0, 0 to 1, 0 to 3, 1 to 2, 1 to 4, 2 to 0, 2 to 3)) {
            hold(key(r, c), 700); assertTrue("$r $c", open()); hold(key(0, 0), 50)
        }
    }

    @Test fun oldDynamicMeasuresAreRenewedOnce() {
        val app = RuntimeEnvironment.getApplication()
        val p = PreferenceManager.getDefaultSharedPreferences(app)
        fun old() = p.edit().putString("theme", KbLook.DYNAMIC).putInt("key_gap", 3).putInt("corner_radius", 10).commit()
        p.edit().clear().putBoolean("preset_init", true).commit(); old()
        ThemePresets.bootstrap(app)
        assertEquals(1, p.getInt("key_gap", 0)); assertEquals(3, p.getInt("corner_radius", 0))
        old(); ThemePresets.bootstrap(app)
        assertEquals("a later choice of one's own stays", 3, p.getInt("key_gap", 0))
        assertTrue(p.getBoolean("dynamic_fit", false))
    }
}
