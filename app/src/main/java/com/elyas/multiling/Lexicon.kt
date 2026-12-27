package com.elyas.multiling

import java.io.DataInputStream
import java.io.File
import java.io.InputStream

/**
 * A language's dictionary and language model, packed into one byte array.
 *
 * Half a million words as Java strings would take tens of megabytes and a
 * second to build. Here they are a trie laid out breadth-first: one byte for
 * a node's letter, one for its number of children, one for the frequency of
 * the word ending there. The children of a node lie side by side, so nothing
 * needs a pointer, and the search ([Decoder]) reads it as it is.
 *
 * Behind the trie sits what the language does with its words: for the 65,000
 * most common, the words that tend to follow each one, and for the most
 * common pairs, the words that follow the pair. Built by
 * `tools/dict/build_lex.py` from a few billion words of text; shipped as
 * `assets/dict/<lang>.kfp` (see [LexUnpack]), unpacked once per version into a file.
 */
class Lexicon private constructor(private val b: ByteArray) {

    /** Nodes; 0 is the root. */
    val size: Int
    val words: Int
    /** The letters of the trie: a node's label indexes this. */
    val alphabet: CharArray
    /** ln of the corpus size, in words. */
    val lnTotal: Float

    private val vocab: Int
    private val oLabel: Int
    private val oKids: Int
    private val oFreq: Int
    private val oNode: Int
    private val oBiN: Int
    private val oBiHi: Int
    private val oBiLo: Int
    private val oBiP: Int
    private val oTriN: Int
    private val oTriHi: Int
    private val oTriLo: Int
    private val oTriP: Int
    private val biTotal: Int
    private val triTotal: Int

    /** First child of every 16th node; the rest is counted from there. */
    private val base: IntArray
    /** The highest frequency in each node's subtree: what the search can
     *  still hope for down that branch. */
    private val best: ByteArray
    /** Title-case / upper-case / never-offer marks, null when there are none. */
    private val flags: ByteArray?
    private val biAt: IntArray
    private val triAt: IntArray
    /** Model words by node, for looking a word up in the model. */
    private val byNode: IntArray
    private val idByNode: IntArray

    init {
        fun i32(at: Int) = (b[at].toInt() and 255) or ((b[at + 1].toInt() and 255) shl 8) or
            ((b[at + 2].toInt() and 255) shl 16) or ((b[at + 3].toInt() and 255) shl 24)
        require(i32(0) == MAGIC) { "not a lexicon" }
        size = i32(4); words = i32(8)
        val a = i32(12)
        vocab = i32(16); biTotal = i32(20); triTotal = i32(24)
        lnTotal = Float.fromBits(i32(28))
        var at = 32
        alphabet = CharArray(a) { ((b[at + it * 2].toInt() and 255) or ((b[at + it * 2 + 1].toInt() and 255) shl 8)).toChar() }
        at += a * 2
        oLabel = at; at += size
        oKids = at; at += size
        oFreq = at; at += size
        val oFlag = at; at += words
        oNode = at; at += vocab * 3
        oBiN = at; at += vocab + 1
        oBiHi = at; at += biTotal
        oBiLo = at; at += biTotal
        oBiP = at; at += biTotal
        oTriN = at; at += biTotal
        oTriHi = at; at += triTotal
        oTriLo = at; at += triTotal
        oTriP = at; at += triTotal
        require(at == b.size) { "lexicon is cut short" }

        base = IntArray((size shr 4) + 1)
        var sum = 1
        for (i in 0 until size) {
            if (i and 15 == 0) base[i shr 4] = sum
            sum += b[oKids + i]
        }
        best = ByteArray(size)
        var next = size
        for (i in size - 1 downTo 0) {
            var m = b[oFreq + i].toInt() and 255
            val k = b[oKids + i].toInt()
            next -= k
            for (c in next until next + k) { val v = best[c].toInt() and 255; if (v > m) m = v }
            best[i] = m.toByte()
        }
        var any = false
        for (i in 0 until words) if (b[oFlag + i].toInt() != 0) { any = true; break }
        flags = if (!any) null else ByteArray(size).also { f ->
            var t = 0
            for (i in 0 until size) if (b[oFreq + i].toInt() != 0) f[i] = b[oFlag + t++]
        }
        biAt = IntArray(vocab + 2)
        for (i in 0..vocab) biAt[i + 1] = biAt[i] + (b[oBiN + i].toInt() and 255)
        triAt = IntArray((biTotal shr 4) + 1)
        sum = 0
        for (i in 0 until biTotal) {
            if (i and 15 == 0) triAt[i shr 4] = sum
            sum += b[oTriN + i]
        }
        val pairs = LongArray(vocab) { (nodeOf(it + 1).toLong() shl 20) or (it + 1).toLong() }
        pairs.sort()
        byNode = IntArray(vocab) { (pairs[it] shr 20).toInt() }
        idByNode = IntArray(vocab) { (pairs[it] and 0xFFFFF).toInt() }
    }

    // ---------------------------------------------------------------- trie
    fun kids(n: Int): Int = b[oKids + n].toInt()
    fun label(n: Int): Int = b[oLabel + n].toInt()
    /** 0 when no word ends here, else its frequency on the log scale. */
    fun freq(n: Int): Int = b[oFreq + n].toInt() and 255
    fun best(n: Int): Int = best[n].toInt() and 255
    fun flag(n: Int): Int = flags?.get(n)?.toInt() ?: 0

    fun firstKid(n: Int): Int {
        var s = base[n shr 4]
        for (i in (n and 15.inv()) until n) s += b[oKids + i]
        return s
    }

    private val letter = HashMap<Char, Int>().also { for ((i, c) in alphabet.withIndex()) it[c] = i }

    /** The label of a letter, or -1. */
    fun labelOf(c: Char): Int = letter[c] ?: -1

    /** The node [word] ends at — whether or not it is a word — or -1. */
    fun find(word: CharSequence): Int {
        var n = 0
        for (c in word) {
            val l = labelOf(c)
            if (l < 0) return -1
            val f = firstKid(n)
            val e = f + kids(n)
            var k = f
            while (k < e && label(k) != l) k++
            if (k == e) return -1
            n = k
        }
        return n
    }

    fun contains(word: CharSequence): Boolean { val n = find(word); return n > 0 && freq(n) > 0 }

    private fun parent(n: Int): Int {
        // the last node whose first child is not past n
        var lo = 0
        var hi = base.size - 1
        while (lo < hi) { val m = (lo + hi + 1) ushr 1; if (base[m] <= n) lo = m else hi = m - 1 }
        var p = lo shl 4
        var f = base[lo]
        while (true) { val k = kids(p); if (n < f + k) return p; f += k; p++ }
    }

    /** The word ending at node [n], as it is written. */
    fun word(n: Int): String {
        val sb = StringBuilder()
        var x = n
        while (x > 0) { sb.append(alphabet[label(x)]); x = parent(x) }
        sb.reverse()
        when (flag(n)) {
            TITLE -> sb.setCharAt(0, sb[0].titlecaseChar())
            UPPER -> for (i in sb.indices) sb.setCharAt(i, sb[i].uppercaseChar())
        }
        return sb.toString()
    }

    /** ln P(word) for a frequency byte. */
    fun lnP(freq: Int): Float = (freq - 1) * STEP - lnTotal

    // --------------------------------------------------------------- model
    /** Words of the model in frequency order: 1 … [modelSize]. */
    val modelSize: Int get() = vocab

    fun nodeOf(id: Int): Int {
        val i = id - 1
        return ((b[oNode + i].toInt() and 255) shl 16) or ((b[oNode + vocab + i].toInt() and 255) shl 8) or
            (b[oNode + 2 * vocab + i].toInt() and 255)
    }

    /** The model's id for the word at node [n], or -1. */
    fun idOf(n: Int): Int {
        if (n <= 0) return -1
        val i = java.util.Arrays.binarySearch(byNode, n)
        return if (i >= 0) idByNode[i] else -1
    }

    fun pairStart(id: Int): Int = biAt[id]
    fun pairEnd(id: Int): Int = biAt[id + 1]
    fun pairWord(e: Int): Int = ((b[oBiHi + e].toInt() and 255) shl 8) or (b[oBiLo + e].toInt() and 255)
    fun pairLnP(e: Int): Float = -(b[oBiP + e].toInt() and 255) * PSTEP

    /** The entry for [next] after [id], or -1. */
    fun pair(id: Int, next: Int): Int {
        val hi = (next shr 8).toByte()
        val lo = next.toByte()
        for (e in biAt[id] until biAt[id + 1]) if (b[oBiLo + e] == lo && b[oBiHi + e] == hi) return e
        return -1
    }

    /** The words after the pair [e]: [tripleStart] until + [triples]. */
    fun triples(e: Int): Int = b[oTriN + e].toInt()
    fun tripleStart(e: Int): Int {
        var s = triAt[e shr 4]
        for (i in (e and 15.inv()) until e) s += b[oTriN + i]
        return s
    }
    fun tripleWord(t: Int): Int = ((b[oTriHi + t].toInt() and 255) shl 8) or (b[oTriLo + t].toInt() and 255)
    fun tripleLnP(t: Int): Float = -(b[oTriP + t].toInt() and 255) * PSTEP

    companion object {
        private const val MAGIC = 0x3258464B // "KFX2"
        /** One step of a frequency byte, in ln units. */
        const val STEP = 0.07f
        /** One step of a model probability. */
        const val PSTEP = 0.12f
        const val TITLE = 1
        const val UPPER = 2
        /** Known, so never "corrected", but never offered either. */
        const val HIDDEN = 3

        /** The app and the keyboard may want the same language at once: one unpacks, the other waits. */
        private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

        fun read(packed: InputStream): Lexicon = Lexicon(LexUnpack.unpack(packed.readBytes()))

        /**
         * The lexicon from its unpacked copy in [dir], or from [open] — the
         * packed asset — leaving a copy there for next time. Reading the copy
         * takes a few milliseconds where unpacking takes a second or two.
         */
        fun load(dir: File, name: String, version: Int, open: () -> InputStream): Lexicon = synchronized(locks.getOrPut(name) { Any() }) {
            val f = File(dir, "$name-$version.lex")
            if (f.exists()) try {
                val a = ByteArray(f.length().toInt())
                DataInputStream(f.inputStream()).use { it.readFully(a) }
                return@synchronized Lexicon(a)
            } catch (_: Exception) {
                f.delete()
            }
            val a = LexUnpack.unpack(open().use { it.readBytes() })
            val lex = Lexicon(a)
            try {
                dir.mkdirs()
                dir.listFiles()?.forEach { if (it.name.startsWith("$name-") && it != f) it.delete() }
                val tmp = File(dir, "$name.tmp")
                tmp.writeBytes(a)
                if (!tmp.renameTo(f)) tmp.delete()
            } catch (_: Exception) {
            }
            lex
        }
    }
}
