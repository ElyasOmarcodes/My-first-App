package com.elyas.multiling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the dictionary engine must get right in every language. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EngineTest {
    private fun store(code: String) = WordStore(RuntimeEnvironment.getApplication(), code).also { it.preload() }
    private fun WordStore.fix(w: String, vararg before: String) = analyse(w, before.toList(), emptyList(), 10, true)
    private fun WordStore.check(cases: String, exact: Boolean = true) {
        val bad = StringBuilder()
        for (c in cases.trim().split(Regex("\\s*[;\\n]\\s*"))) {
            val (typed, want) = c.split(">").map { it.trim() }
            val r = fix(typed)
            val got = r.target?.word ?: typed
            if (exact && got != want || !exact && r.cands.take(3).none { it.word == want })
                bad.append("$typed: wanted $want, got $got, offered ${r.cands.take(5).map { it.word }}\n")
        }
        assertEquals("", bad.toString())
    }

    /** What the phone unpacks is, byte for byte, what lexpack.c packed. */
    @Test fun dictionariesUnpackExactly() {
        val want = mapOf("ps" to "c06289e24fcf7338", "fa" to "e0685f4bd735edb2", "ur" to "7cb485e94807fc8d",
            "ar" to "c51635bc25b3d3c5", "en" to "16bc235e3f567aa6")
        for ((l, sum) in want) {
            val packed = RuntimeEnvironment.getApplication().assets.open("dict/$l.kfp").use { it.readBytes() }
            val t = System.nanoTime()
            val a = LexUnpack.unpack(packed)
            println("unpacked $l in ${(System.nanoTime() - t) / 1000000} ms")
            val got = java.security.MessageDigest.getInstance("SHA-256").digest(a).take(8).joinToString("") { "%02x".format(it) }
            assertEquals(l, sum, got)
        }
    }

    /** One slip at the start, in the middle and at the end; a neighbour in
     *  any direction, a missing, extra, doubled or swapped letter. */
    @Test fun english() = store("en").check("""
        yhe > the; teh > the; thier > their; becausw > because; keyboatd > keyboard; hapoy > happy; freind > friend; wirk > work
        tomorow > tomorrow; peopel > people; langusge > language; dont > don't; im > I'm; i > I
        somethinf > something; wuestion > question; helllo > hello; beautful > beautiful; inthe > in the
        house > house; looking > looking; Kabul > Kabul""")

    @Test fun pashto() = store("ps").check("""
        خپلع > خپله; پښتز > پښتو; دپاکستان > د پاکستان; داقتصاد > د اقتصاد; ووایع > ووایه; افغانستتان > افغانستان; ژوتد > ژوند
        هیوداونه > هیوادونه; کوم > کوم; څنګه > څنګه; ملګرو > ملګرو""")

    @Test fun persian() = store("fa").check("""
        دوسن > دوست; سلاک > سلام; کتلب > کتاب; خانوادخ > خانواده; ایرتن > ایران; خوب > خوب""")

    @Test fun arabic() = store("ar").check("""
        الكتلب > الكتاب; مدرسه > مدرسه; السلان > السلام; الى > إلى; العالن > العالم; كبير > كبير""")

    @Test fun urdu() = store("ur").check("""
        پاکستام > پاکستان; زندفی > زندگی; کتلب > کتاب; اسکوک > اسکول; کےلئے > کیلئے""", exact = false)

    @Test fun similarWordsAreOffered() {
        val c = store("en").fix("hoise").cands.map { it.word }
        assertTrue(c.toString(), c.take(4).contains("house") && c.size >= 6)
    }

    /** A pair used once is offered, and used twice comes first. */
    @Test fun nextWordIsLearnedAtOnce() {
        val s = store("ps"); s.clearLearned()
        s.learnSequence(listOf("زما"), "کیبورډ")
        assertTrue(s.predict(listOf("زما"), 4, true).toString(), "کیبورډ" in s.predict(listOf("زما"), 4, true).take(2))
        s.learnSequence(listOf("زما"), "کیبورډ")
        assertEquals("کیبورډ", s.predict(listOf("زما"), 4, true).first())
        // a new habit overtakes the old one
        repeat(4) { s.learnSequence(listOf("زما"), "وطن") }
        assertEquals("وطن", s.predict(listOf("زما"), 4, true).first())
    }

    /** The same few words must not follow everything. */
    @Test fun nextWordsDependOnTheWordBefore() {
        for ((l, ws) in listOf("ps" to "پښتو ښه کابل ښوونځي نن مننه", "en" to "good new thank happy united how")) {
            val s = store(l)
            val all = ws.split(' ').map { s.predict(listOf(it), 4, true) }
            all.forEachIndexed { i, w -> println("$l ${ws.split(' ')[i]} -> $w") }
            assertTrue(all.toString(), all.flatten().toSet().size >= 13)
        }
    }

    /** Typing a slip over and over never teaches it. */
    @Test fun slipsAreNotLearned() {
        val s = store("ps"); s.clearLearned()
        for (w in "هغخ خپلع ووایع کولع ښځخ دکور".split(' ')) {
            repeat(12) { s.observe(w, WordStore.Signal.TYPED, false) }
            assertFalse(w, s.isLearnedVisible(w))
        }
    }
}
