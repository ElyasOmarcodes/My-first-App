package com.elyas.multiling

/**
 * Unpacks a dictionary written by `tools/dict/lexicon/lexpack.c`.
 *
 * The packer knows what it packs. From the letters before it, from the same
 * word without its first letter, from the frequency of the word it grew out
 * of, it guesses every bit and stores only how wrong the guess was; this
 * makes the same guesses in the same order. The result is about a
 * fifth smaller than the best xz can do.
 *
 * Slow next to a plain decompressor (a second or two), so [Lexicon.load]
 * keeps the result in a file. Everything is integer arithmetic: the two
 * sides must agree to the last bit. Change nothing here without the C file.
 */
class LexUnpack private constructor(private val a: ByteArray) {

    companion object {
        const val MAGIC = 0x3358464B // "KFX3"
        fun unpack(packed: ByteArray): ByteArray = LexUnpack(packed).run()

        private const val TB = 18
        private const val MAXC = 12
        private const val G1 = -0x61c8864f          // 0x9E3779B1 - 2^32
        private const val G2 = 0x2545F491
        private const val G3 = -0x7a143595          // 0x85EBCA6B - 2^32
        private const val G4 = -0x3d4d51cb          // 0xC2B2AE35 - 2^32
        private const val TOP = Int.MIN_VALUE

        private fun lg(v: Int) = 32 - Integer.numberOfLeadingZeros(v)
    }

    // -------------------------------------------------------------- the coder
    private val tab = IntArray(1 shl TB)
    private val wt = IntArray(1024 * MAXC)
    private val sq = IntArray(4096)
    private val st = IntArray(4096)
    private val rec = IntArray(256) { 65536 * 5 / (5 * it + 9) }
    private val conf = IntArray(256) { 256 * (2 * it + 1) / (2 * it + 6) }
    private val ctx = IntArray(MAXC)
    private val base = IntArray(MAXC)
    private val idx = IntArray(MAXC)
    private val inp = IntArray(MAXC)
    private var nc = 0
    private var ms = 0
    private var x1 = 0
    private var x2 = -1
    private var xx = 0
    private var pos = 0

    init {
        var e = 1L shl 30
        sq[2048] = 32768
        for (i in 1 until 2048) {
            e = (e * 1077944429L) shr 30
            val p = minOf(((e shl 16) / (e + (1L shl 30))).toInt(), 65535 - 16)
            sq[2048 + i] = p; sq[2048 - i] = 65536 - p
        }
        sq[0] = sq[1]
        var k = 0
        for (i in 0 until 4096) {
            val p = i * 16 + 8
            while (k < 4095 && sq[k] < p) k++
            st[i] = k - 2048
        }
    }

    private fun reset() { tab.fill(32768 shl 8); wt.fill(18000) }

    private fun next(): Int = if (pos < a.size) a[pos++].toInt() and 255 else 0

    /** Says what the next bit depends on. */
    private fun c(v: Int) {
        val n = nc
        ctx[n] = ((v + n + 1) * G1) xor ((v ushr 7) * G4) xor (n shl 24)
        nc = n + 1
    }

    /** [node]: 0 for a yes or no, else the bits of the number so far under a leading 1. */
    private fun bit(node: Int): Int {
        val tab = tab; val wt = wt; val idx = idx; val inp = inp; val n = nc
        val w0 = ms * MAXC
        var loc = 0
        var fresh = true
        if (node != 0) {
            val d = (31 - Integer.numberOfLeadingZeros(node)) % 3
            fresh = d == 0
            loc = if (fresh) 1 else (node and ((1 shl d) - 1)) or (1 shl d)
        }
        var dot = 0L
        for (i in 0 until n) {
            if (fresh) {
                var h = (ctx[i] + node * G1) * G2
                h = h xor (h ushr 15)
                h *= G3
                h = h ushr (32 - TB)
                base[i] = if (node != 0) h and 7.inv() else h
            }
            val j = base[i] + loc
            idx[i] = j
            val v = tab[j]
            val seen = v and 255
            val s = if (seen == 0) 0 else (st[(v ushr 12) and 4095] * conf[seen]) shr 8
            inp[i] = s
            dot += s.toLong() * wt[w0 + i]
        }
        val x = (dot shr 16).toInt()
        val p = sq[(if (x > 2047) 2047 else if (x < -2047) -2047 else x) + 2048]
        val mid = x1 + ((((x2 - x1).toLong() and 0xFFFFFFFFL) * p) ushr 16).toInt()
        val b: Int
        if ((xx xor TOP) <= (mid xor TOP)) { b = 1; x2 = mid } else { b = 0; x1 = mid + 1 }
        while ((x1 xor x2) and (0xFF shl 24) == 0) {
            xx = (xx shl 8) or next()
            x1 = x1 shl 8
            x2 = (x2 shl 8) or 255
        }
        val err = (b shl 16) - p
        val goal = if (b == 1) 65535 else 0
        for (i in 0 until n) {
            wt[w0 + i] += ((inp[i].toLong() * err * 3 + (1 shl 17)) shr 18).toInt()
            val j = idx[i]
            val v = tab[j]
            val seen = v and 255
            var q = v shr 8
            q += (((goal - q).toLong() * rec[seen]) shr 16).toInt()
            tab[j] = (q shl 8) or (if (seen < 250) seen + 1 else seen)
        }
        return b
    }

    private fun sym(bits: Int): Int {
        var n = 1
        for (i in 0 until bits) n = n * 2 + bit(n)
        return n - (1 shl bits)
    }

    /** A number by its length first: for words, whose numbers are ranks. */
    private fun rank(first: Int, perBit: Int, mix: (Int, Int) -> Int): Int {
        var x = 1
        for (k in 0 until 5) { ms = first + k * perBit; x = x * 2 + bit(x) }
        val nb = x - 32
        if (nb == 0) return 0
        for (i in 0 until nc) ctx[i] = ctx[i] xor (nb * 0x1234567)
        var w = 1
        for (k in 0 until nb - 1) { ms = mix(nb, k); w = w * 2 + bit(w) }
        return w
    }

    // ---------------------------------------------------------- the dictionary
    private fun i32(at: Int) = (a[at].toInt() and 255) or ((a[at + 1].toInt() and 255) shl 8) or
        ((a[at + 2].toInt() and 255) shl 16) or ((a[at + 3].toInt() and 255) shl 24)

    private fun run(): ByteArray {
        require(i32(0) == MAGIC) { "not a packed lexicon" }
        val size = i32(4); val words = i32(8); val letters = i32(12)
        val vocab = i32(16); val pairs = i32(20); val triples = i32(24)
        val head = 32 + 2 * letters
        val oL = head; val oK = oL + size; val oF = oK + size; val oG = oF + size; val oN = oG + words
        val oBN = oN + 3 * vocab; val oBH = oBN + vocab + 1; val oBL = oBH + pairs; val oBP = oBL + pairs
        val oTN = oBP + pairs; val oTH = oTN + pairs; val oTL = oTH + triples; val oTP = oTL + triples
        val o = ByteArray(oTP + triples)
        System.arraycopy(a, 0, o, 0, head)
        o[3] = '2'.code.toByte()
        fun u(at: Int) = o[at].toInt() and 255
        pos = head
        for (i in 0 until 4) xx = (xx shl 8) or next()

        // ---- the trie, node by node
        val par = IntArray(size + 1); val kid = IntArray(size + 1); val link = IntArray(size + 1)
        val dep = ByteArray(size + 1); val exact = ByteArray(size + 1); val flag = ByteArray(size + 1)
        var next = 1; var g = 0; var lastFlag = 0
        val kb = lg(letters)
        reset()
        nc = 0
        o[oL] = sym(8).toByte()
        for (n in 0 until size) {
            val p = par[n]; val q = par[p]; val r = par[q]; val s = par[r]; val k = link[n]
            val l1 = if (n != 0) u(oL + n) + 1 else 0
            val l2 = if (p != 0) u(oL + p) + 1 else 0
            val l3 = if (q != 0) u(oL + q) + 1 else 0
            val l4 = if (r != 0) u(oL + r) + 1 else 0
            val l5 = if (s != 0) u(oL + s) + 1 else 0
            val o2 = l1 shl 6 or l2; val o3 = o2 shl 6 or l3; val o4 = o3 shl 6 or l4; val o5 = o4 shl 6 or l5
            val d = dep[n].toInt()
            val first = n == 0 || kid[p] == n
            val pf = if (n != 0) u(oF + p) else 0
            val sf = if (first) 0 else u(oF + n - 1)
            val x = exact[n].toInt()
            val fl = if (x != 0) u(oF + k) else 0
            val nk = if (n != 0) minOf(o[oK + p].toInt(), 7) else 0
            val dm = minOf(d, 15)
            nc = 0; c(o2 shl 1 or (if (pf > 0) 1 else 0)); c(o5); c(d shl 12 or (l1 shl 4) or (nk shl 1) or (if (first) 1 else 0))
            ms = dm * 2 + x
            var f = 0
            if (bit(0) == 1) {
                nc = 0; c(fl shl 1 or x)
                c((pf shr 3 shl 14) or (fl shr 3 shl 8) or (sf shr 3 shl 2) or x)
                c(d shl 4 or nk)
                var y = 1
                for (i in 7 downTo 0) { ms = 64 + i * 2 + x; y = y * 2 + bit(y) }
                f = y - 256
                o[oF + n] = f.toByte()
                if (g < words) {
                    nc = 0; c(lastFlag); c(d); c(if (pf > 0) flag[p].toInt() else 9); ms = 90
                    lastFlag = sym(2)
                    o[oG + g] = lastFlag.toByte(); flag[n] = lastFlag.toByte()
                }
                g++
            }
            var cnt = 0; var prev = 0
            var lc = if (n != 0) kid[k] else 0
            val le = if (n != 0) lc + o[oK + k] else 0
            kid[n] = next
            val f3 = if (f != 0) 1 + (f shr 4) else 0
            val isWord = if (f > 0) 1 else 0
            while (true) {
                while (lc < le && u(oL + lc) < prev) lc++
                val hint = if (lc < le) u(oL + lc) + 1 else 0
                val c2 = minOf(cnt, 3)
                nc = 0
                c(o2 shl 8 or (prev shl 2) or c2)
                c(o3 shl 3 or (c2 shl 1) or isWord)
                c((o5 * 4 + c2) * 2 + isWord)
                c(hint shl 12 or (l1 shl 4) or (c2 shl 1) or x)
                c(d shl 12 or (cnt shl 7) or (f3 shl 1) or x)
                c((if (hint > 0) 1 shl 16 else 0) or (u(oF + k) shr 2 shl 8) or (f3 shl 3) or (c2 shl 1) or x)
                ms = 100 + dm * 8 + c2 * 2 + x
                if (bit(0) == 0) break
                nc = 0
                c(l1 shl 6 or prev); c(o2 shl 6 or prev); c(o4 * 61 + prev); c(o5 * 61 + prev)
                c(hint shl 7 or (prev shl 1) or x); c(prev shl 6 or d)
                var y = 1; val h = hint - 1; var on = hint > 0
                for (i in kb - 1 downTo 0) {
                    val e2 = if (on) 1 + (h shr i and 1) else 0
                    ms = 260 + (kb - 1 - i) * 12 + e2 * 4 + x * 2 + (if (cnt > 0) 1 else 0)
                    y = y * 2 + bit(y)
                    if (on && (y and 1) != (h shr i and 1)) on = false
                }
                val l = y - (1 shl kb)
                o[oL + next] = l.toByte(); prev = l + 1; par[next] = n; dep[next] = (d + 1).toByte()
                if (n != 0) {
                    // the same word without its first letter
                    var z = k; var e1 = if (x != 0 || d == 1) 1 else 0
                    while (true) {
                        var t = kid[z]; val te = t + o[oK + z]
                        while (t < te && u(oL + t) != l) t++
                        if (t < te) { link[next] = t; exact[next] = e1.toByte(); break }
                        if (z == 0) break
                        z = link[z]; e1 = 0
                    }
                }
                next++; cnt++
            }
            o[oK + n] = cnt.toByte()
        }

        // ---- the words of the model: the most frequent ones
        nc = 1; ctx[0] = 77; ms = 500
        val least = sym(8)
        val at = IntArray(257)
        for (n in 0 until size) at[256 - u(oF + n)]++
        // at[i]: where the words of frequency 255 - i start
        run { var sum = 0; for (i in 0..256) { val t = at[i]; at[i] = sum; sum += t } }
        for (n in 0 until size) {
            val f = u(oF + n)
            if (f < least || f == 0) continue
            if (f == least) { nc = 0; c(dep[n].toInt()); c(u(oL + n)); ms = 501; if (bit(1) == 0) continue }
            val m = at[256 - f]++
            if (m < vocab) { o[oN + m] = (n shr 16).toByte(); o[oN + vocab + m] = (n shr 8).toByte(); o[oN + 2 * vocab + m] = n.toByte() }
        }

        // ---- which word follows which
        reset()
        val start = IntArray(vocab + 2); val cls = IntArray(vocab + 1)
        for (i in 1..vocab) {
            val n = (u(oN + i - 1) shl 16) or (u(oN + vocab + i - 1) shl 8) or u(oN + 2 * vocab + i - 1)
            cls[i] = (u(oL + n) + 1 shl 6) or (u(oL + par[n]) + 1)
        }
        var n1 = 0
        for (i in 0..vocab) {
            val li = lg(i) * 4 + (if (i != 0) (i shl 2 shr (lg(i) - 1)) and 3 else 0)
            nc = 0; c(li shl 8 or n1); ms = 510
            n1 = sym(8)
            o[oBN + i] = n1.toByte(); start[i + 1] = start[i] + n1
        }
        var e = 0
        for (i in 0..vocab) {
            var pp = 0; var p2 = 0; val bn = u(oBN + i)
            for (j in 0 until bn) {
                nc = 0; c(pp shl 8 or p2); c(pp shl 6 or minOf(bn, 63)); ms = 520 + minOf(j, 7)
                p2 = pp; pp = sym(8)
                o[oBP + e++] = pp.toByte()
            }
        }
        reset(); e = 0
        val mixA = { nb: Int, k: Int -> 600 + nb * 4 + minOf(k, 3) }
        for (i in 0..vocab) {
            var q1 = 0; var q2 = 0
            for (j in 0 until u(oBN + i)) {
                nc = 0; c(u(oBP + e) shr 2); c(q1); c(q2); c(cls[q1])
                q2 = q1; q1 = rank(540 + minOf(j, 7), 8, mixA)
                o[oBH + e] = (q1 shr 8).toByte(); o[oBL + e] = q1.toByte(); e++
            }
        }
        fun pair(x: Int) = (u(oBH + x) shl 8) or u(oBL + x)

        // ---- and which follows a pair: mostly what follows its second word
        reset(); e = 0
        for (i in 0..vocab) for (j in 0 until u(oBN + i)) {
            nc = 0; c((u(oBP + e) shr 2 shl 5) or lg(i)); c(pair(e)); ms = 700
            o[oTN + e++] = sym(4).toByte()
        }
        e = 0; var t = 0
        val mixB = { nb: Int, _: Int -> 790 + nb }
        for (i in 0..vocab) for (j in 0 until u(oBN + i)) {
            val tn = o[oTN + e].toInt()
            if (tn > 0) {
                val w = pair(e); val from = start[w]; val n0 = start[w + 1] - from
                var used = 0; var pp = 0; var q1 = 0
                for (y in 0 until tn) {
                    nc = 0; c(pp shl 3 or y); c((u(oBP + e) shr 2 shl 3) or y); c(pp shl 8 or (if (n0 != 0) u(oBP + from) else 255))
                    c(y shl 5 or tn); c(lg(i) shl 8 or pp); ms = 710 + y
                    pp = sym(8)
                    o[oTP + t] = pp.toByte()
                    var v = -1
                    for (z in 0 until minOf(n0, 32)) {
                        if (used ushr z and 1 != 0) continue
                        val id = pair(from + z)
                        nc = 0; c(z shl 3 or y); c(id); c((cls[i] shl 6) or (cls[id] shr 6))
                        ms = 730 + minOf(z, 15) * 2 + (if (y > 0) 1 else 0)
                        if (bit(1) == 1) { used = used or (1 shl z); v = id; break }
                    }
                    if (v < 0) {
                        nc = 0; c(pp shr 2); c(cls[w]); c(cls[i] or (1 shl 14)); c(w); c(q1); c(i)
                        v = rank(780, 0, mixB)
                    }
                    q1 = v
                    o[oTH + t] = (v shr 8).toByte(); o[oTL + t] = v.toByte(); t++
                }
            }
            e++
        }
        return o
    }
}
