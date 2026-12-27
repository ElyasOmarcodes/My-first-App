package com.elyas.multiling

/**
 * Finds the dictionary words a typed string may stand for.
 *
 * The string is aligned with paths of the trie by dynamic programming: a
 * letter may be another one, be missing, be one too many or trade places with
 * its neighbour, anywhere in the word, each at the price [Slips] puts on it.
 * Paths are taken best first — the frequency of the best word still ahead,
 * less the slips so far — so the search ends as soon as nothing left could
 * beat what it has found. That takes a few thousand steps whatever the size
 * of the dictionary; [MAX_STEPS] is there for the strings nothing matches.
 */
class Decoder(private val lex: Lexicon, private val slips: Slips) {

    /** One reading. [err] is what the slips cost if the word was typed to its
     *  end, [ahead] the cost when more of it is still to come. */
    class Hit(val node: Int, val err: Float, val ahead: Float)

    /** A typed string prepared for matching. */
    inner class Query(typed: String, near: List<List<Pair<Char, Float>>>) {
        val text = typed.lowercase()
        val n = text.length
        private val A = lex.alphabet.size
        /** The price of reading typed letter i as each letter of the trie. */
        private val sub = Array(n) { FloatArray(A) { FAR } }
        /** The price of typed letter i being one too many. */
        private val extra = FloatArray(n)
        private val typedLabel = IntArray(n) { lex.labelOf(text[it]) }
        val limit = when { n <= 1 -> 0.1f; n == 2 -> 5.2f; n <= 4 -> 7.6f; n <= 7 -> 11f; else -> 14f }
        private val zwnj = lex.labelOf('\u200C')
        private val mark = lex.labelOf('\'')

        init {
            for (i in 0 until n) {
                val c = text[i]
                val alts = if (near.size == n) slips.complete(c, near[i]) else slips.forLetter(c)
                for ((ch, v) in alts) { val l = lex.labelOf(ch.lowercaseChar()); if (l >= 0 && v < sub[i][l]) sub[i][l] = v }
                var x = if (i == 0) 6.3f else if (i == n - 1) 5.9f else 5.2f
                if (i > 0 && text[i - 1] == c) x = 3.0f
                // one finger on two keys: the extra letter sits beside its neighbour
                else if (i > 0 && beside(text[i - 1], c) || i + 1 < n && beside(text[i + 1], c)) x -= 0.9f
                extra[i] = x
            }
        }

        private fun beside(a: Char, b: Char) = slips.forLetter(a).any { it.first == b && it.second < 5.1f }

        /** The price of a letter of the word (label [l], after [prev]) that
         *  was never typed, with [i] letters typed so far. */
        private fun missing(l: Int, prev: Int, i: Int): Float = when {
            l == zwnj || l == mark -> 0.6f
            l == prev -> 2.8f
            i == 0 -> 6.4f
            i == n -> 5.8f
            else -> 5.0f
        }

        /** Row for the next letter [l] of a word: rows live in [r], each n+1
         *  long, at [at]; [p] is the row before, [g] the one before that. */
        private fun step(r: FloatArray, at: Int, p: Int, g: Int, l: Int, prev: Int, j: Int): Float {
            var least = INF
            val first = if (j <= 3) r[p] + missing(l, prev, 0) else INF
            r[at] = first
            if (first < least) least = first
            for (i in 1..n) {
                if (i - j > BAND || j - i > BAND) { r[at + i] = INF; continue }
                var v = r[p + i - 1] + if (l >= 0) sub[i - 1][l] else FAR
                val x = r[at + i - 1] + extra[i - 1]
                if (x < v) v = x
                val m = r[p + i] + missing(l, prev, i)
                if (m < v) v = m
                if (g >= 0 && i > 1 && l >= 0 && typedLabel[i - 2] == l && typedLabel[i - 1] == prev && l != prev) {
                    val t = r[g + i - 2] + if (i == 2) 4.8f else 4.0f
                    if (t < v) v = t
                }
                r[at + i] = v
                if (v < least) least = v
            }
            return least
        }

        private fun root(r: FloatArray) { r[0] = 0f; for (i in 1..n) r[i] = r[i - 1] + extra[i - 1] }

        /** The best [k] words, by frequency and slips alone. */
        fun search(k: Int): List<Hit> {
            if (n == 0) return emptyList()
            val w = n + 1
            val cap = POOL
            val rows = rowsFor(cap * w)
            root(rows)
            pNode[0] = 0; pParent[0] = -1; pDepth[0] = 0; pAhead[0] = INF
            var used = 1
            heapSize = 0
            push(0f, 0)
            val top = Top(k)
            var steps = 0
            while (heapSize > 0 && steps < MAX_STEPS) {
                val bound = heapKey[0]
                if (top.full && bound <= top.worst) break
                val p = pop()
                steps++
                val node = pNode[p]
                val j = pDepth[p] + 1
                if (j > n + 16) continue
                val pr = p * w
                val gr = if (pParent[p] >= 0) pParent[p] * w else -1
                val prev = if (node == 0) -1 else lex.label(node)
                val ahead = minOf(pAhead[p] + MORE, rows[pr + n] + LATER + MORE)
                val f = lex.firstKid(node)
                for (c in f until f + lex.kids(node)) {
                    if (used == cap) return top.list()
                    val at = used * w
                    val least = step(rows, at, pr, gr, lex.label(c), prev, j)
                    val end = rows[at + n]
                    val go = least <= limit
                    val done = ahead < limit + 9f
                    if (!go && !done) continue
                    val q = lex.freq(c)
                    if (q > 0) {
                        val e = if (end <= limit) end else INF
                        val best = minOf(e, ahead)
                        if (best < INF) top.offer(q * Lexicon.STEP - best, c, e, ahead)
                    }
                    if (lex.kids(c) == 0) continue
                    val hope = lex.best(c) * Lexicon.STEP - (if (go) minOf(least, ahead) else ahead)
                    if (top.full && hope <= top.worst) continue
                    pNode[used] = c; pParent[used] = p; pDepth[used] = j; pAhead[used] = ahead
                    push(hope, used)
                    used++
                }
            }
            return top.list()
        }

        /** The cost of reading the typed text as [word] alone: to its end,
         *  and as a beginning of it. */
        fun against(word: String): Hit? {
            val m = word.length
            if (m == 0 || m + 3 < n || m > n + 16) return null
            val w = n + 1
            val rows = rowsFor((m + 1) * w)
            root(rows)
            var ahead = INF
            var prev = -1
            for (j in 1..m) {
                val l = lex.labelOf(word[j - 1].lowercaseChar())
                ahead = minOf(ahead + MORE, rows[(j - 1) * w + n] + LATER + MORE)
                val least = step(rows, j * w, (j - 1) * w, if (j > 1) (j - 2) * w else -1, l, prev, j)
                if (least > limit && ahead > limit + 9f) return null
                prev = l
            }
            val e = rows[m * w + n]
            return if (e > limit && ahead > limit + 9f) null else Hit(-1, if (e <= limit) e else INF, ahead)
        }
    }

    // ------------------------------------------------------------ workspace
    private var rowBuf = FloatArray(0)
    private fun rowsFor(size: Int): FloatArray { if (rowBuf.size < size) rowBuf = FloatArray(size); return rowBuf }
    private val pNode = IntArray(POOL)
    private val pParent = IntArray(POOL)
    private val pDepth = IntArray(POOL)
    private val pAhead = FloatArray(POOL)
    private val heapKey = FloatArray(POOL + 1)
    private val heapAt = IntArray(POOL + 1)
    private var heapSize = 0

    private fun push(key: Float, at: Int) {
        var i = heapSize++
        while (i > 0) {
            val p = (i - 1) ushr 1
            if (heapKey[p] >= key) break
            heapKey[i] = heapKey[p]; heapAt[i] = heapAt[p]; i = p
        }
        heapKey[i] = key; heapAt[i] = at
    }

    private fun pop(): Int {
        val out = heapAt[0]
        val key = heapKey[--heapSize]
        val at = heapAt[heapSize]
        var i = 0
        while (true) {
            var c = 2 * i + 1
            if (c >= heapSize) break
            if (c + 1 < heapSize && heapKey[c + 1] > heapKey[c]) c++
            if (heapKey[c] <= key) break
            heapKey[i] = heapKey[c]; heapAt[i] = heapAt[c]; i = c
        }
        heapKey[i] = key; heapAt[i] = at
        return out
    }

    /** The best few hits, kept without sorting. */
    private class Top(private val k: Int) {
        private val score = FloatArray(k)
        private val hits = arrayOfNulls<Hit>(k)
        private var n = 0
        private var low = 0
        val full get() = n == k
        val worst get() = score[low]
        fun offer(s: Float, node: Int, err: Float, ahead: Float) {
            val at = if (n < k) n++ else { if (s <= score[low]) return; low }
            score[at] = s; hits[at] = Hit(node, err, ahead)
            if (n == k) { low = 0; for (i in 1 until k) if (score[i] < score[low]) low = i }
        }
        fun list(): List<Hit> = (0 until n).sortedByDescending { score[it] }.map { hits[it]!! }
    }

    companion object {
        const val INF = 1e6f
        /** A letter from across the keyboard. */
        private const val FAR = 7.4f
        /** The word goes on: a constant, and a little per letter to come. */
        private const val LATER = 1.0f
        private const val MORE = 0.32f
        private const val BAND = 3
        private const val POOL = 14000
        private const val MAX_STEPS = 5000
    }
}
