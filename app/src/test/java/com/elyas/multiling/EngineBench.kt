package com.elyas.multiling

import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Random

/**
 * Measures the dictionary engine on real sentences typed by a simulated
 * thumb. Run with -Pbench=<dir>, which holds <lang>.txt, one sentence a line;
 * -PbenchLang=ps,ur limits the languages. Results go to <dir>/<lang>.out.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EngineBench {
    private val dir = System.getProperty("bench").orEmpty()
    private val langs = System.getProperty("benchLang").orEmpty().split(',').filter { it.isNotBlank() }

    /** A thumb: where it lands, and the letters it skips, doubles or swaps. */
    class Thumb(lang: Language, seed: Long) {
        val rnd = Random(seed)
        val keys = ArrayList<SpatialModel.KeyBox>()
        val host = HashMap<Char, Char>()
        init {
            for ((r, row) in lang.rows.withIndex()) {
                val u = row.sumOf { it.width.toDouble() }.toFloat(); var x = 0f
                for (k in row) {
                    val w = k.width / u * 1080f
                    if (k.code == 0 && k.label.length == 1 && k.label[0].isLetter()) {
                        keys.add(SpatialModel.KeyBox(k.label[0], x + w / 2, (r + .5f) * 150f, w / 2, 75f))
                        host[k.label[0]] = k.label[0]
                    }
                    x += w
                }
            }
            for (row in lang.rows) for (k in row) if (k.code == 0 && k.label.length == 1)
                for (s in listOfNotNull(k.shifted) + k.alternates) if (s.length == 1) host.getOrPut(s[0]) { k.label[0] }
        }
        val tap = ArrayList<List<Pair<Char, Float>>>()
        fun type(word: String): String {
            val sb = StringBuilder(); tap.clear()
            val cs = word.toMutableList()
            var i = 0
            while (i < cs.size) {
                if (i + 1 < cs.size && rnd.nextFloat() < .004f) { val t = cs[i]; cs[i] = cs[i + 1]; cs[i + 1] = t }
                val c = cs[i]
                val r = rnd.nextFloat()
                if (r < .006f && cs.size > 2) { i++; continue }
                press(c, sb)
                if (r > .996f) press(c, sb)
                i++
            }
            return sb.toString()
        }
        private fun press(c: Char, sb: StringBuilder) {
            val k = keys.firstOrNull { it.ch == host[c] }
            if (k == null) { sb.append(c); tap.add(listOf(c to 0f)); return }
            val x = k.cx + rnd.nextGaussian().toFloat() * k.hw * 2 * .24f
            val y = k.cy + rnd.nextGaussian().toFloat() * k.hh * 2 * .21f
            val hit = keys.minByOrNull { val dx = maxOf(0f, kotlin.math.abs(x - it.cx) - it.hw); val dy = maxOf(0f, kotlin.math.abs(y - it.cy) - it.hh); dx * dx + dy * dy }!!
            val ch = if (hit.ch == k.ch && rnd.nextFloat() > .01f) c else hit.ch
            sb.append(ch)
            tap.add(SpatialModel.alternativesFor(SpatialModel.Tap(hit.ch, x, y), keys))
        }
    }

    @Test fun engine() {
        assumeTrue(dir.isNotEmpty())
        for (l in langs.ifEmpty { listOf("ps", "fa", "ur", "ar", "en") }) one(l)
    }

    /** Without what is only a matter of spelling or a missed space. */
    private fun plain(w: String) = w.lowercase().map { "کګیاهوی"["كگىأةؤي".indexOf(it).takeIf { i -> i >= 0 } ?: return@map if (it in "إآ") 'ا' else it] }
        .filter { it !in " \u200c" }.joinToString("")

    private fun one(code: String) {
        val out = File(dir, "$code.out").printWriter()
        val t0 = System.nanoTime()
        val s = WordStore(RuntimeEnvironment.getApplication(), code); s.preload()
        out.println("load ${(System.nanoTime() - t0) / 1000000} ms")
        val t1 = System.nanoTime(); WordStore(RuntimeEnvironment.getApplication(), code).preload()
        out.println("load again ${(System.nanoTime() - t1) / 1000000} ms")
        val lines = File(dir, "$code.txt").readLines().take(700)
        val thumb = Thumb(Layouts.byCode(code), 5)
        var ok = 0; var harm = 0; var spelt = 0; var slips = 0; var fixed = 0; var wrong = 0; var seen3 = 0; var unk = 0; var slipFlag = 0; var harmFlag = 0; var realSlip = 0
        var next = 0; var next4 = 0
        val times = ArrayList<Long>()
        val log = StringBuilder()
        for (line in lines) {
            val ctx = ArrayList<String>()
            for (w in line.split(' ')) {
                if (ctx.isNotEmpty()) { next++; if (s.predict(ctx.takeLast(3), 4, true).any { it.equals(w, true) }) next4++ }
                val t = thumb.type(w)
                if (t.isEmpty()) continue
                if (times.size < 6000) for (i in 1..t.length) {
                    val a = System.nanoTime(); s.analyse(t.take(i), ctx.takeLast(3), thumb.tap.take(i), 10, true); times.add(System.nanoTime() - a)
                }
                val r = s.analyse(t, ctx.takeLast(3), thumb.tap, 10, true)
                val got = r.target?.word ?: t
                if (!s.contains(w)) unk++
                if (t == w) {
                    ok++
                    if (got != w) {
                        if (plain(got) == plain(w)) spelt++ else { harm++; log.append("HARM $w > $got\n") }
                    }
                    if (r.slip) harmFlag++
                } else {
                    slips++
                    if (r.known) realSlip++
                    if (got.equals(w, true)) fixed++ else if (got != t) { wrong++; log.append("WRONG $w: $t > $got\n") } else log.append("LEFT $w: $t known=${r.known} | ${r.cands.take(4).joinToString(" ") { it.word }}\n")
                    if (got.equals(w, true) || r.cands.take(3).any { it.word.equals(w, true) }) seen3++
                    if (r.slip || r.target != null) slipFlag++
                }
                ctx.add(w)
            }
        }
        times.sort()
        out.println("words typed right $ok, spoiled $harm (${"%.2f".format(100.0 * harm / ok)}%), respelt $spelt, flagged as slip ${"%.2f".format(100.0 * harmFlag / ok)}%, not in dictionary $unk")
        out.println("slips $slips (${realSlip} made another word): fixed ${"%.1f".format(100.0 * fixed / slips)}%, wrong word ${"%.1f".format(100.0 * wrong / slips)}%, in top 3 ${"%.1f".format(100.0 * seen3 / slips)}%, recognised as slip ${"%.1f".format(100.0 * slipFlag / slips)}%")
        out.println("next word among 4: ${"%.1f".format(100.0 * next4 / next)}%")
        out.println("time per key: median ${times[times.size / 2] / 1000} us, 95% ${times[times.size * 95 / 100] / 1000} us, 99% ${times[times.size * 99 / 100] / 1000} us, max ${times.last() / 1000} us")
        // a user with habits: the same messages again and again
        val u = WordStore(RuntimeEnvironment.getApplication(), code); u.preload(); u.clearLearned()
        val mine = File(dir, "$code.txt").readLines().drop(1000).take(40)
        for (round in 0..2) {
            var n = 0; var h = 0; var h1 = 0
            for (line in mine) {
                val ctx = ArrayList<String>()
                for (w in line.split(' ')) {
                    if (ctx.isNotEmpty()) { n++; val p = u.predict(ctx.takeLast(3), 4, true); if (p.any { it.equals(w, true) }) h++; if (p.firstOrNull().equals(w, true)) h1++ }
                    u.learnSequence(ctx.takeLast(3), w); ctx.add(w)
                }
            }
            out.println("habits, time ${round + 1}: next word among 4 ${"%.0f".format(100.0 * h / n)}%, first ${"%.0f".format(100.0 * h1 / n)}%")
        }
        out.println(log); out.close()
    }
}
