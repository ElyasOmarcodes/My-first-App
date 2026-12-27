package com.elyas.multiling

import android.content.Context
import java.io.File
import kotlin.math.min

/** What an e-mail address looks like, and how one is completed. */
object EmailText {
    private val FULL = Regex("[A-Za-z0-9](?:[A-Za-z0-9._%+\\-]{0,62}[A-Za-z0-9_%+\\-])?" +
        "@(?:[A-Za-z0-9](?:[A-Za-z0-9\\-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z]{2,24}")

    /** Offered after the @, the most common first. */
    val COMMON = listOf("gmail.com", "yahoo.com", "hotmail.com", "outlook.com", "icloud.com", "live.com")

    /** Real domains that sit one letter away from a common one. */
    private val REAL = setOf("ymail.com", "mail.com", "email.com", "gmx.com", "live.co", "life.com")

    fun isAddress(s: String) = s.length <= 254 && ".." !in s && FULL.matches(s)

    fun isAddressChar(ch: Char) = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in "._%+-@"

    /** The run of address characters that ends at the cursor. */
    fun tokenAt(before: CharSequence): String {
        var i = before.length
        while (i > 0 && isAddressChar(before[i - 1])) i--
        return before.substring(i)
    }

    /** The common domain [domain] was probably meant to be, or null. */
    fun slipOf(domain: String): String? {
        val d = domain.lowercase()
        if (d in COMMON || d in REAL) return null
        return COMMON.firstOrNull { distance(d, it) == 1 }
    }

    /**
     * Whole addresses for "name@…": first the domains this person uses, then
     * the common ones. A mistyped domain gets its correction.
     */
    fun complete(token: String, own: List<String>): List<String> {
        val at = token.indexOf('@')
        if (at < 1 || token.indexOf('@', at + 1) >= 0) return emptyList()
        val name = token.substring(0, at)
        if (!isAddress("$name@a.com")) return emptyList()
        val typed = token.substring(at + 1).lowercase()
        val fits = (own + COMMON).distinct().filter { it.startsWith(typed) && it != typed }
        val out = if (fits.isEmpty()) listOfNotNull(slipOf(typed)) else fits
        return out.map { "$name@$it" }
    }

    /** Edits between two short words, a swap of neighbours counting as one. */
    private fun distance(a: String, b: String): Int {
        if (kotlin.math.abs(a.length - b.length) > 1) return 9
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val same = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = min(min(d[i - 1][j], d[i][j - 1]) + 1, d[i - 1][j - 1] + same)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1])
                d[i][j] = min(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }
}

/**
 * The e-mail addresses this person writes. They are kept in the app's own
 * files and never in the word dictionary, whose words may be exported.
 */
class EmailStore(private val context: Context) {

    private class Entry(val address: String, var uses: Int, var time: Long)

    private var list: ArrayList<Entry>? = null
    private fun file() = File(context.filesDir, "emails.txt")

    private fun load(): ArrayList<Entry> {
        list?.let { return it }
        val l = ArrayList<Entry>()
        try {
            val f = file()
            if (f.exists()) f.forEachLine { line ->
                val p = line.split('\t')
                if (p.size == 3 && EmailText.isAddress(p[0]))
                    l.add(Entry(p[0], p[1].toIntOrNull() ?: 1, p[2].toLongOrNull() ?: 0))
            }
        } catch (_: Exception) {
        }
        list = l
        return l
    }

    private fun save() {
        val text = load().joinToString("\n") { "${it.address}\t${it.uses}\t${it.time}" }
        val f = file()
        Io.writer.execute { try { f.writeText(text) } catch (_: Exception) {} }
    }

    /** [address] was written or picked. */
    fun use(address: String, sure: Boolean = false) {
        if (!EmailText.isAddress(address)) return
        val l = load()
        val now = System.currentTimeMillis()
        val e = l.firstOrNull { it.address.equals(address, true) }
        if (e != null) { e.uses++; e.time = now }
        else {
            // a domain that looks mistyped has to be written twice first
            l.add(Entry(address, if (sure) 2 else 1, now))
            if (l.size > MAX) l.remove(l.minByOrNull { rank(it, now) }!!)
        }
        save()
    }

    fun remove(address: String) {
        if (load().removeAll { it.address.equals(address, true) }) save()
    }

    /** Often used and lately used come first. */
    private fun rank(e: Entry, now: Long): Double =
        e.uses / (1.0 + (now - e.time).coerceAtLeast(0) / (30.0 * 86_400_000))

    private fun ranked(): List<Entry> {
        val now = System.currentTimeMillis()
        return load().filter { it.uses > 1 || EmailText.slipOf(it.address.substringAfter('@')) == null }
            .sortedByDescending { rank(it, now) }
    }

    fun all(): List<String> = ranked().map { it.address }

    fun has(address: String) = load().any { it.address.equals(address, true) }

    /** A saved address begins with [token]. */
    fun begins(token: String) = load().any { it.address.startsWith(token, true) }

    /** What to offer for [token]; an empty token lists the usual ones. */
    fun suggest(token: String, max: Int = 5): List<String> {
        val saved = ranked()
        val out = LinkedHashSet<String>()
        saved.filter { it.address.startsWith(token, true) && !it.address.equals(token, true) }
            .mapTo(out) { it.address }
        if ('@' in token) out.addAll(EmailText.complete(token, saved.map { it.address.substringAfter('@').lowercase() }))
        return out.take(max)
    }

    private companion object { const val MAX = 60 }
}
