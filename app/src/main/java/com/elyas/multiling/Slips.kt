package com.elyas.multiling

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * What typing slips cost on one language's layout, as -ln of how likely each
 * is, so they add up with the language model's probabilities.
 *
 * A letter is confused with another for one of four reasons, and each has its
 * own price: its key lies beside the one meant, in any of the eight
 * directions; it shares the key and Shift was missed; it is another spelling
 * of the same letter (ی ي ې, ا أ إ, ہ ھ); or it sounds the same (ز ذ ض ظ).
 */
class Slips(lang: Language) {

    /** Letter keys in a unit layout: 1 = a tenth of the width, one row. */
    private val keys = ArrayList<SpatialModel.KeyBox>()
    /** Letters reached by Shift or a long press on a key. */
    private val sameKey = HashMap<Char, ArrayList<Char>>()
    private val host = HashMap<Char, Char>()
    private val alike = HashMap<Char, ArrayList<Pair<Char, Float>>>()
    private val cache = HashMap<Char, List<Pair<Char, Float>>>()
    /** Letters of the row above the space bar: hit in place of a space. */
    val aboveSpace = HashSet<Char>()

    init {
        for ((r, row) in lang.rows.withIndex()) {
            val units = row.sumOf { it.width.toDouble() }.toFloat()
            var x = 0f
            for (k in row) {
                val w = k.width / units * 10f
                if (k.code == 0 && k.label.length == 1 && k.label[0].isLetter()) {
                    val c = k.label[0]
                    keys.add(SpatialModel.KeyBox(c, x + w / 2, r + 0.5f, w / 2, 0.5f))
                    if (r == lang.rows.size - 1) aboveSpace.add(c)
                    for (s in listOfNotNull(k.shifted) + k.alternates) {
                        if (s.length != 1 || !s[0].isLetter() || s[0] == c) continue
                        sameKey.getOrPut(c) { ArrayList() }.let { if (s[0] !in it) it.add(s[0]) }
                    }
                }
                x += w
            }
        }
        val base = keys.map { it.ch }.toSet()
        for (k in keys) host[k.ch] = k.ch
        for ((c, l) in sameKey) for (s in l) if (s !in base) host.getOrPut(s) { c }
        for ((group, cost) in GROUPS[lang.code].orEmpty() + GROUPS.getValue("")) {
            for (a in group) for (b in group) if (a != b) {
                val l = alike.getOrPut(a) { ArrayList() }
                val i = l.indexOfFirst { it.first == b }
                if (i < 0) l.add(b to cost) else if (cost < l[i].second) l[i] = b to cost
            }
        }
    }

    /**
     * What a tap on [ch] could have meant, with the price of each, when all
     * we know is the letter: the finger is taken to have hit the key's centre.
     */
    fun forLetter(ch: Char): List<Pair<Char, Float>> = cache.getOrPut(ch) {
        val h = host[ch]
        val k = keys.firstOrNull { it.ch == h }
        complete(ch, if (k == null) listOf(ch to 0f)
            else SpatialModel.alternativesFor(SpatialModel.Tap(k.ch, k.cx, k.cy), keys))
    }

    /**
     * [near] — the keys a touch could have been aimed at — plus everything
     * else [ch] is taken for: letters under Shift, spellings, sound-alikes.
     */
    fun complete(ch: Char, near: List<Pair<Char, Float>>): List<Pair<Char, Float>> {
        val m = LinkedHashMap<Char, Float>()
        fun put(c: Char, v: Float) { val o = m[c]; if (o == null || v < o) m[c] = v }
        put(ch, 0f)
        for ((c, v) in near) {
            put(c, if (c == ch) 0f else if (host[ch] == c) SHIFT else v)
            for (s in sameKey[c].orEmpty()) put(s, if (s == ch) 0f else v + SHIFT)
        }
        for ((c, v) in alike[ch].orEmpty()) put(c, v)
        return m.entries.map { it.key to it.value }
    }

    companion object {
        /** Shift (or the long press) missed, or hit by mistake. */
        const val SHIFT = 3.1f

        private val GROUPS: Map<String, List<Pair<String, Float>>> = mapOf(
            "" to listOf("کك" to 0.4f, "گګ" to 0.6f, "یيى" to 1.0f, "اآ" to 1.5f, "ههہ" to 0.8f, "ههةۀۃ" to 1.8f,
                "سصث" to 3.4f, "زذضظ" to 3.4f, "تط" to 3.4f, "هحہ" to 3.6f, "عا" to 4.2f, "غق" to 4.0f, "وؤ" to 1.8f, "ائءأإ" to 2.6f),
            "ps" to listOf("یيېۍئے" to 1.5f, "ړر" to 3.0f, "ټت" to 3.0f, "ډد" to 3.0f, "ښشخ" to 3.0f, "ږژزګ" to 3.2f,
                "ڼن" to 3.0f, "څسڅچ" to 3.4f, "ځزج" to 3.4f, "پف" to 4.2f, "خح" to 3.8f),
            "ar" to listOf("اأإآ" to 0.8f, "ىي" to 0.8f, "ةه" to 0.9f, "ئيء" to 1.9f, "ؤوء" to 1.9f, "ضظ" to 2.6f, "ذد" to 3.4f),
            "ur" to listOf("یيىے" to 1.9f, "ہهھۃة" to 1.5f, "ںن" to 1.7f, "ئءی" to 1.8f, "ٹت" to 2.8f, "ڈد" to 2.8f, "ڑر" to 2.8f),
            "fa" to listOf("یيئ" to 1.4f),
            "en" to listOf("ae" to 4.3f, "ei" to 4.3f, "ou" to 4.5f, "ck" to 4.6f, "cs" to 4.4f, "sz" to 4.4f, "iy" to 4.5f)
        )
    }
}
