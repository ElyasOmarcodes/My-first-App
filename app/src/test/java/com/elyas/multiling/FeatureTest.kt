package com.elyas.multiling

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.preference.PreferenceManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.TimeUnit

/** The keyboard service at work in a text field. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
class FeatureTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private lateinit var ime: MultilingIME
    private lateinit var ic: BaseInputConnection
    private lateinit var view: View
    private val text get() = ic.editable.toString()

    private fun idle(ms: Long = 100) = Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)
    private fun <T> get(n: String): T = ReflectionHelpers.getField(ime, n)
    private fun page() = get<Any>("mode").toString()
    private val kv get() = get<KeyboardView>("keyboardView")

    private fun start(vararg prefs: Pair<String, Any>) {
        val e = PreferenceManager.getDefaultSharedPreferences(app).edit().clear()
        e.putString("app_lang", "ps")
        for ((k, v) in prefs) when (v) { is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is String -> e.putString(k, v); is Set<*> -> e.putStringSet(k, v.map { it.toString() }.toSet()) }
        e.commit()
        ime = Robolectric.buildService(MultilingIME::class.java).create().get()
        view = ime.onCreateInputView()
        field()
    }

    private fun field(type: Int = InputType.TYPE_CLASS_TEXT, hint: String? = null, had: String = "", options: Int = 0) {
        if (::ic.isInitialized) ime.onFinishInputView(true)
        ic = object : BaseInputConnection(View(app), true) {}
        ic.commitText(had, 1)
        ReflectionHelpers.setField(android.inputmethodservice.InputMethodService::class.java, ime, "mStartedInputConnection", ic)
        val i = EditorInfo().apply { inputType = type; hintText = hint; imeOptions = options }
        ReflectionHelpers.setField(android.inputmethodservice.InputMethodService::class.java, ime, "mInputEditorInfo", i)
        ime.onStartInput(i, false); ime.onStartInputView(i, false); layout()
    }

    private fun layout() {
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, 0))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight); idle()
    }

    /** What the app reports after every change. */
    private fun moved() { val n = android.text.Selection.getSelectionEnd(ic.editable); ime.onUpdateSelection(0, 0, n, n, -1, -1) }

    private fun type(s: String) { for (c in s) { if (c == ' ') ime.onSpecial(Keys.SPACE) else ime.onChar(c.toString()); moved() }; idle() }

    private fun strip(): List<String> {
        val bar = get<android.widget.LinearLayout>("suggestionBar")
        return (0 until bar.childCount).mapNotNull { (bar.getChildAt(it) as? TextView)?.text?.toString() }
    }
    private fun pick(s: String) {
        val bar = get<android.widget.LinearLayout>("suggestionBar")
        (0 until bar.childCount).map { bar.getChildAt(it) }.first { (it as? TextView)?.text?.toString() == s }.performClick()
        moved(); idle()
    }
    private fun saved() = EmailStore(app).also { Io.writer.submit {}.get() }.all()

    private val mailType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS

    @Test fun addresses() {
        for (s in listOf("info@example.com", "a@b.co", "first.last+tag@mail.example.edu.af", "x_1@yahoo.com")) assertTrue(s, EmailText.isAddress(s))
        for (s in listOf("info@", "@x.com", "a@b", "a..b@x.com", "a@x..com", "a@b.c", "a b@x.com", "a.@x.com", "a@-x.com", "ا@x.com")) assertFalse(s, EmailText.isAddress(s))
        assertEquals("info@example.com", EmailText.tokenAt("زما پته:info@example.com"))
        assertEquals("gmail.com", EmailText.slipOf("gmial.com")); assertEquals("gmail.com", EmailText.slipOf("gmail.con"))
        for (d in listOf("gmail.com", "ymail.com", "mail.com", "example.com", "yahoo.fr")) assertNull(d, EmailText.slipOf(d))
        assertEquals("ali@gmail.com", EmailText.complete("ali@", emptyList()).first())
        assertEquals(listOf("ali@kabul.edu.af"), EmailText.complete("ali@ka", listOf("kabul.edu.af")))
        assertEquals(listOf("ali@gmail.com"), EmailText.complete("ali@gmial.com", emptyList()))
    }

    @Test fun mailIsRememberedAndOffered() {
        start()
        type("ali.khan@example.com ")
        assertEquals("ali.khan@example.com ", text)
        assertEquals(listOf("ali.khan@example.com"), saved())
        // its pieces are not words to learn
        assertTrue(get<Collection<*>>("pendingWords").isEmpty())

        field(mailType)
        assertEquals("offered before a letter is typed", "ali.khan@example.com", strip().first())
        pick("ali.khan@example.com")
        assertEquals("ali.khan@example.com", text)

        field()
        type("ali")
        assertTrue(strip().toString(), "ali.khan@example.com" in strip())
        pick("ali.khan@example.com")
        assertEquals("ali.khan@example.com ", text)
    }

    @Test fun domainIsCompleted() {
        start(); field(InputType.TYPE_CLASS_TEXT, hint = "ایمیل یا شمېره")
        type("sara22@")
        assertEquals("sara22@gmail.com", strip().first())
        type("ya"); assertEquals(listOf("sara22@yahoo.com"), strip())
        pick("sara22@yahoo.com"); assertEquals("sara22@yahoo.com", text)
        assertEquals(listOf("sara22@yahoo.com"), saved())
    }

    @Test fun addressIsKeptWhenTheFieldCloses() {
        start(); field(mailType); type("me@example.org"); field()
        assertEquals(listOf("me@example.org"), saved())
    }

    @Test fun prefilledAddressIsNotCounted() {
        start(); field(mailType, had = "other@example.org"); field()
        assertEquals(emptyList<String>(), saved())
    }

    @Test fun privateFieldsStayPrivate() {
        start()
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD); type("me@example.org ")
        field(options = 0x1000000); type("me@example.org ")
        field(); assertEquals(emptyList<String>(), saved())
        start("mail_suggest" to false); type("me@example.org "); assertEquals(emptyList<String>(), saved())
    }

    @Test fun mistypedDomainNeedsTwoUses() {
        start(); type("ali@gmial.com "); assertEquals(emptyList<String>(), saved())
        type("ali@gmial.com "); assertEquals(listOf("ali@gmial.com"), saved())
    }

    // ---------------------------------------------------------------- pages
    private fun corner(): KeyDef {
        val rows = ReflectionHelpers.callInstanceMethod<List<List<KeyDef>>>(ime, "currentRows")
        return rows.last().first()
    }

    @Test fun everyPageLeadsBackWhereItCameFrom() {
        start()
        for (p in listOf(Keys.EDIT_PANEL, Keys.NUMPAD, Keys.EMOJI, Keys.KAOMOJI, Keys.CLIPBOARD)) {
            ime.onSpecial(p); assertNotEquals("LETTERS", page())
            ime.onSpecial(Keys.ABC); assertEquals("LETTERS", page())
            for (s in listOf(Keys.SYM to "SYM1", Keys.SYM2 to "SYM2")) {
                ime.onSpecial(s.first); ime.onSpecial(p); ime.onSpecial(Keys.ABC)
                assertEquals("from ${s.second} through $p", s.second, page())
            }
            ime.onSpecial(Keys.ABC); assertEquals("LETTERS", page())
        }
        // the corner key wears the sign of where it leads
        ime.onSpecial(Keys.EDIT_PANEL); assertEquals(Keys.ABC, corner().code); assertTrue(corner().label.startsWith("ا"))
        ime.onSpecial(Keys.ABC)
        ime.onSpecial(Keys.SYM); ime.onSpecial(Keys.EDIT_PANEL); assertEquals("۱۲۳", corner().label)
        ime.onSpecial(Keys.ABC); ime.onSpecial(Keys.ABC); assertEquals("LETTERS", page())
        // through several pages, and round in a circle
        ime.onSpecial(Keys.EDIT_PANEL); ime.onSpecial(Keys.CLIPBOARD); ime.onSpecial(Keys.ABC); assertEquals("EDIT", page())
        ime.onSpecial(Keys.NUMPAD); ime.onSpecial(Keys.EDIT_PANEL); ime.onSpecial(Keys.ABC); assertEquals("LETTERS", page())
        // the lit icon of the open page closes it
        ime.onSpecial(Keys.EMOJI); ime.onSpecial(Keys.KAOMOJI); ime.onSpecial(Keys.KAOMOJI); assertEquals("LETTERS", page())
    }

    @Test fun numberFieldKeepsItsPad() {
        start(); field(InputType.TYPE_CLASS_NUMBER); assertEquals("NUMPAD", page())
        ime.onSpecial(Keys.EDIT_PANEL); ime.onSpecial(Keys.ABC); assertEquals("NUMPAD", page())
        ime.onSpecial(Keys.ABC); assertEquals("LETTERS", page())
    }

    // --------------------------------------------------------------- delete
    @Test fun heldDeleteSpeedsUpToALimit() {
        val pauses = (0..200).map { DeleteRamp.pause(it) }
        assertTrue(pauses.min() >= 30); assertEquals(60L, pauses.last())
        assertTrue((20..199).all { pauses[it + 1] <= pauses[it] })
        fun after(ms: Long): Int { var t = 0L; var i = 0; var w = 0; while (t < ms) { w += DeleteRamp.words(i); t += DeleteRamp.pause(i); i++ }; return w }
        println("words gone after 1,2,3,4,5,6 s: " + (1..6).map { after(it * 1000L) })
        assertEquals(0, after(700)); assertTrue(after(6500) >= 100)
        assertEquals(4, DeleteRamp.length("یو دوه", 1) + 1)
        assertEquals("line break is a step of its own", 1, DeleteRamp.length("یو\n", 1))
        assertEquals(5, DeleteRamp.length("یو\nدوه  ", 1)); assertEquals(7, DeleteRamp.length("ab cd ef", 2).also { } + 2)
    }

    @Test fun wordsGoFromTheText() {
        start(); type("سلام زموږ ښکلی کلی "); ime.onDeleteWords(1); moved(); assertEquals("سلام زموږ ښکلی ", text)
        ime.onDeleteWords(2); moved(); assertEquals("سلام ", text); ime.onDeleteWords(2); ime.onDeleteWords(1); assertEquals("", text)
    }

    // -------------------------------------------------------- screen reader
    @Test fun everyKeyHasAName() {
        start("speak_keys" to true)
        for (p in listOf(0, Keys.SYM, Keys.SYM2, Keys.EDIT_PANEL, Keys.NUMPAD)) {
            if (p != 0) ime.onSpecial(p); layout()
            assertTrue(kv.keyCount > 15)
            val names = (0 until kv.keyCount).map { kv.keyName(it) }
            assertTrue("$p $names", names.none { it.isBlank() || it.startsWith("⌫") || it == "↵" })
            println("$p: " + names.joinToString(" | "))
            val prov = androidx.core.view.ViewCompat.getAccessibilityDelegate(kv)!!.getAccessibilityNodeProvider(kv)!!
            for (i in 0 until kv.keyCount) {
                val n = prov.createAccessibilityNodeInfo(i)!!
                assertEquals(names[i], n.contentDescription.toString()); assertTrue(n.isTextEntryKey)
            }
        }
        ime.onSpecial(Keys.ABC); ime.onSpecial(Keys.ABC); ime.onSpecial(Keys.ABC); layout()
        assertEquals("LETTERS", page())
        val a = (0 until kv.keyCount).first { kv.keyName(it) == "پشتو رې" }
        val prov = androidx.core.view.ViewCompat.getAccessibilityDelegate(kv)!!.getAccessibilityNodeProvider(kv)!!
        prov.performAction(a, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null)
        assertEquals("ړ", text)
        val sh = (0 until kv.keyCount).first { kv.keyName(it) == "ش" }
        assertTrue(prov.performAction(sh, android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        ReflectionHelpers.getField<List<TextView>>(kv, "gridViews").first { it.text == "ښ" }.performClick()
        assertEquals("ړښ", text)
        field(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertTrue("letters of a password are not named", (0 until kv.keyCount).none { kv.keyName(it) == "پشتو رې" })
    }

    // ------------------------------------------------------ hand, passwords
    @Test fun oneHand() {
        start(); val full = kv.width; assertEquals(1080, full)
        ime.onSpecial(Keys.HAND_RIGHT); layout()
        assertEquals(1080 * 82 / 100, kv.width)
        val board = get<View>("rootView"); assertEquals(1080 - kv.width, board.left)
        ime.onSpecial(Keys.HAND_LEFT); layout(); assertEquals(0, board.left)
        ime.onSpecial(Keys.EMOJI); layout(); assertTrue(board.width < full); ime.onSpecial(Keys.ABC)
        ime.onSpecial(Keys.HAND_LEFT); layout(); assertEquals(full, kv.width)
    }

    @Test fun passwordManagerIsAskedForChips() {
        start()
        val r = ime.onCreateInlineSuggestionsRequest(android.os.Bundle())!!
        val s = r.inlinePresentationSpecs.single()
        assertTrue(s.minSize.height > 0 && s.maxSize.width > s.minSize.width)
        assertTrue(androidx.autofill.inline.UiVersions.getVersions(s.style).isNotEmpty())
        PreferenceManager.getDefaultSharedPreferences(app).edit().putBoolean("autofill_bar", false).commit()
        assertNull(ime.onCreateInlineSuggestionsRequest(android.os.Bundle()))
        // like the views Android makes: their size is only in their layout params
        val chips = List(2) { android.widget.FrameLayout(app).apply { layoutParams = android.view.ViewGroup.LayoutParams(400, 90) } }
        get<FillStrip>("fillStrip").show(chips, kv.look); layout()
        assertEquals(View.VISIBLE, get<View>("fillStrip").visibility)
        assertEquals(listOf(400, 400), chips.map { it.width }); assertEquals(90, chips[0].height)
        assertTrue("both in sight", chips[1].left in 400..500); assertTrue("centred", chips[0].top > 0)
        field(); assertEquals("gone in the next field", View.GONE, get<View>("fillStrip").visibility)
    }

    // ------------------------------------------------ the control page again
    private fun sel() = android.text.Selection.getSelectionStart(ic.editable).let { a ->
        val b = android.text.Selection.getSelectionEnd(ic.editable); text.substring(minOf(a, b), maxOf(a, b)) }

    private fun put(t: String, at: Int) {
        ic.editable!!.clear(); ic.commitText(t, 1); ic.setSelection(at, at)
        ime.onUpdateSelection(0, 0, at, at, -1, -1); idle()
    }
    private fun arrow(code: Int, times: Int) = repeat(times) {
        ime.onSpecial(code)
        ime.onUpdateSelection(0, 0, minOf(ss(), se()), maxOf(ss(), se()), -1, -1)
    }
    private fun ss() = android.text.Selection.getSelectionStart(ic.editable)
    private fun se() = android.text.Selection.getSelectionEnd(ic.editable)

    @Test fun selectKeyMakesTheArrowsSelect() {
        start()
        put("سلام زموږ کلی", 5)
        ime.onSpecial(Keys.EDIT_PANEL); ime.onSpecial(Keys.SHIFT)
        arrow(Keys.ARROW_LEFT, 5); assertEquals("left is onwards in Pashto", "زموږ ", sel())
        arrow(Keys.ARROW_RIGHT, 2); assertEquals("and back again", "زمو", sel())
        arrow(Keys.ARROW_RIGHT, 5); assertEquals("across the start", "م ", sel())
        arrow(Keys.END, 1); assertEquals("زموږ کلی", sel())
        arrow(Keys.HOME, 1); assertEquals("سلام ", sel())
        // a restart of the input while selecting does not end it
        ime.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT; initialSelStart = 0; initialSelEnd = 5 }, true)
        assertTrue(ReflectionHelpers.getField(ime, "selectMode"))
        put("one two", 3); ime.onSpecial(Keys.SHIFT); ime.onSpecial(Keys.SHIFT)
        arrow(Keys.ARROW_RIGHT, 4); assertEquals(" two", sel())
        put("a\uD83D\uDC4D\uD83C\uDFFDb", 1); ime.onSpecial(Keys.SHIFT); ime.onSpecial(Keys.SHIFT)
        arrow(Keys.ARROW_RIGHT, 1); assertTrue("an emoji is one step or two, never half", sel().length in listOf(2, 4))
        ime.onSpecial(Keys.SHIFT); assertFalse(ReflectionHelpers.getField(ime, "selectMode"))
    }

    private fun litIcons(): List<String> {
        val bar = get<android.widget.LinearLayout>("suggestionBar")
        return (0 until bar.childCount).map { bar.getChildAt(it) }.filter { it.isSelected }.map { it.contentDescription.toString() }
    }

    @Test fun controlIconFollowsThePageAtOnce() {
        start()
        val name = ime.getString(R.string.menu_control)
        for (typed in listOf("", "سلا")) {
            if (typed.isNotEmpty()) type(typed)
            repeat(3) {
                ime.onSpecial(Keys.EDIT_PANEL); assertEquals("without waiting", listOf(name), litIcons()); idle()
                assertEquals(listOf(name), litIcons())
                ime.onSpecial(Keys.ABC); assertEquals(emptyList<String>(), litIcons()); idle(300)
                assertEquals(emptyList<String>(), litIcons())
            }
        }
        // space sits between undo and redo and writes one
        field(); ime.onSpecial(Keys.EDIT_PANEL)
        val row = ReflectionHelpers.callInstanceMethod<List<List<KeyDef>>>(ime, "currentRows").last()
        assertEquals(listOf(Keys.ABC, Keys.UNDO, Keys.SPACE, Keys.REDO, Keys.ENTER), row.map { it.code })
        ime.onSpecial(Keys.SPACE); assertEquals(" ", text); assertEquals("EDIT", page())
    }

    @Test fun shiftIsLitOnlyByAFinger() {
        start("languages" to setOf("en"))
        val caps = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        field(caps)
        assertEquals("sentence start: capitals", 1, kv.shiftState); assertTrue(kv.shiftAuto)
        android.os.SystemClock.sleep(500)
        ime.onSpecial(Keys.SHIFT); assertEquals(0, kv.shiftState)
        android.os.SystemClock.sleep(500); idle(500)
        ime.onSpecial(Keys.SHIFT); assertEquals(1, kv.shiftState); assertFalse(kv.shiftAuto)
    }

    @Test fun keyboardGlidesToTheOtherHand() {
        start("one_hand" to "right"); layout()
        val board = get<View>("rootView"); val was = board.left; assertTrue(was > 0)
        // frames one after another, as on a phone, not all at once
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        ime.onSpecial(Keys.HAND_LEFT)
        view.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, 0))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        view.viewTreeObserver.dispatchOnPreDraw()
        assertEquals(0, board.left); assertEquals("starts where it was", was.toFloat(), board.x, 1f)
        val path = List(8) { idle(48); board.x }
        println("glide: $path")
        assertTrue("moves in steps, one way: $path", path.zipWithNext().all { (p, q) -> q <= p } && path.count { it > 1f && it < was - 1f } >= 3)
        idle(1000); assertEquals(0f, board.x, 0.5f); assertEquals(1f, board.scaleX, 0.001f)
    }

    /** Somebody who updates gets the lesson about holding a key, once, and
     *  cannot pass it before it has shown one key. */
    @Test fun holdLessonIsSeenOnceByEveryone() {
        val c = RuntimeEnvironment.getApplication()
        val p = androidx.preference.PreferenceManager.getDefaultSharedPreferences(c)
        p.edit().clear().putString("app_lang", "ps").putBoolean("app_lang_chosen", true).putBoolean("intro_done", true).commit()
        assertTrue("an update shows it", IntroActivity.needed(c))
        val a = org.robolectric.Robolectric.buildActivity(IntroActivity::class.java).setup().get()
        val next = a.findViewById<android.view.View>(R.id.intro_next)
        assertEquals(android.view.View.VISIBLE, a.findViewById<android.view.View>(R.id.page_hold).visibility)
        assertEquals(android.view.View.GONE, a.findViewById<android.view.View>(R.id.page_welcome).visibility)
        assertFalse("not before the example", next.isEnabled)
        val tour = (a.findViewById<android.view.ViewGroup>(R.id.hold_stage)).getChildAt(0) as HoldTourView
        val b = android.graphics.Bitmap.createBitmap(400, 300, android.graphics.Bitmap.Config.ARGB_8888)
        tour.at = 1000; tour.draw(android.graphics.Canvas(b))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(HoldTour.needed(c))
        tour.at = 12000; tour.draw(android.graphics.Canvas(b))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(next.isEnabled)
        assertFalse(HoldTour.needed(c))
        next.performClick()
        assertTrue(a.isFinishing)
        assertFalse("and never again", IntroActivity.needed(c))
    }
}
