package com.elyas.multiling

import android.content.Context
import org.tukaani.xz.XZInputStream
import java.io.File
import kotlin.math.ln

/**
 * On-device word store powering suggestions.
 *
 * Three sources, fully offline:
 *  - a bundled frequency dictionary per language (assets/dict/<lang>.txt.xz,
 *    LZMA2-compressed; lines are "word<TAB>frequency" sorted by frequency,
 *    highest first) built from the Leipzig news corpora merged with word
 *    counts from each language's Wikipedia
 *  - words learned from the user's typing ("dict_<lang>.txt")
 *  - imported word lists (merged into the learned file), one word per line
 *    or "word<TAB>count".
 *
 * Modelled on Samsung Keyboard's SwiftKey/Fluency setup:
 *  - a temporary model ([sessionLearn]): a word committed in a field is
 *    offered again in that field at once, and forgotten with the field;
 *  - the lasting model ([observe]) only learns words that survive in the
 *    text, and a new word is shown from its second occasion;
 *  - word sequences up to four words long ([learnSequence]) for next-word
 *    prediction, backing off from the longest known context, with the
 *    start of a message as a context of its own;
 *  - auto-replacement only ever targets a dictionary word ([Cand.static]),
 *    weighed with [replaceReading]; a correction the user undid goes on the
 *    revoked list ([revoke]) and is never made again.
 *
 * ## How new words are learned
 *
 * Modelled on the user-history dictionary of Android's own keyboard (AOSP
 * LatinIME, the base Gboard grew from), not on a repeat counter. A counter at
 * any threshold eventually swallows a habitual typo; what separates a word
 * the user means from a slip is what happens AROUND it:
 *
 *  1. **It has to survive.** The keyboard does not learn a word when it is
 *     typed, only once the user has moved on and it is still in the text
 *     ([MultilingIME] holds the last few words back and checks). Deleting it,
 *     backspacing into it, or replacing it with a suggestion withdraws it —
 *     the same "unlearn on backspace / on revert" rule LatinIME applies.
 *  2. **Levels, not counts.** Each separate occasion raises a word one
 *     level; repeats within [OCCASION_SECONDS] are one occasion, so typing a
 *     word five times in one message is still one piece of evidence. A word
 *     is offered from [VISIBLE] and trusted (no longer corrected, used to
 *     correct others) from [TRUSTED] — LatinIME's MIN_VISIBLE_LEVEL is 2.
 *  3. **Deliberate acts count more.** Tapping the typed word on the strip,
 *     or undoing an autocorrection, is the user saying "this is my word":
 *     it becomes visible at once. Long-press "add" makes it permanent.
 *  4. **Suspects need twice the evidence.** A word one slip away from a
 *     common word, or one the decoder had a confident correction for, takes
 *     two occasions per level instead of one — it can still be learned (a
 *     real word is allowed to look like another), it just has to prove it.
 *  5. **Forgetting.** Unused words lose a level every [DECAY_SECONDS]
 *     (LatinIME: 15 days); one-off entries that never got anywhere vanish
 *     after [DISCARD_SECONDS]. So an old typo fades instead of living
 *     forever, while words in real use stay.
 *  6. **Removal sticks.** Deleting a word from the strip blocks it, so it is
 *     never quietly relearned; only an explicit "add" brings it back.
 */
class WordStore(private val context: Context, private val langCode: String) {

    companion object {
        // ---- edit costs, in units where 1.0 is "one whole wrong character"
        /** Substituting a character the spatial model does not link at all. */
        private const val MISMATCH = 1.0f
        /** A substitution known only from the static layout neighbour map. */
        private const val FALLBACK_SUB = 0.55f
        /** The user typed a character the word does not have. */
        private const val INS_COST = 0.9f
        /** The user missed a character the word has. */
        private const val DEL_COST = 0.9f
        /** Two adjacent characters swapped — common and cheap. */
        private const val TRANSPOSE_COST = 0.7f
        // ---- auto-replace only: how unlikely each slip is, calibrated as a
        // touch model sees them (70 log-frequency points per unit ≈ a factor
        // of 5.7). A key beside the intended one comes from the taps
        // (0.28-1.0); a missed or extra letter is an everyday slip of fast
        // typing; a key from across the keyboard almost never is.
        /** A letter far from the one typed (~1 in 150 as likely as no slip). */
        private const val FAR_SUB = 3.5f
        /** A letter typed that the word does not have. */
        private const val AC_INS = 1.2f
        /** A letter of the word the user did not type. */
        private const val AC_DEL = 1.2f
        /** A doubled letter typed once, or a single one typed twice. */
        private const val AC_DOUBLE = 0.6f
        /** Two letters swapped. */
        private const val AC_SWAP = 1.2f
        /** A missed or extra first letter. */
        private const val AC_EDGE = 2.5f
        /** An extra letter at the very end. */
        private const val AC_INS_END = 2.0f
        /** Auto-replace only: a letter missing after the last typed one. */
        private const val END_DEL = 2.0f
        /** Auto-replace only: added when a reading needs more slips than allowed. */
        private const val BEYOND_LIMITS = 3.0f
        // slip counters packed into one Long, eight bits each
        private const val OP_INS = 1L
        private const val OP_DEL = 1L shl 8
        private const val OP_SWAP = 1L shl 16
        private const val OP_SUB = 1L shl 24
        private const val OP_END = 1L shl 32

        /** Unreachable cell — larger than any budget, safe to add to. */
        private const val INF = 1e6f

        // ---- learning levels (see the class comment)
        /** From this level a learned word is offered on the strip. */
        const val VISIBLE = 2
        /** From this level it is a dictionary word: never autocorrected away,
         *  and allowed to be the target of a correction. */
        const val TRUSTED = 3
        private const val MAX_LEVEL = 15
        /** Hand-added words sit above every typed level and never decay. */
        const val EXPLICIT = 100
        /** Removed by the user: never relearned from typing. */
        private const val BLOCKED = -1

        /** Repeats closer together than this are one occasion. */
        private const val OCCASION_SECONDS = 10 * 60
        /** An unused word drops one level per this much time. */
        private const val DECAY_SECONDS = 15 * 24 * 60 * 60
        /** A level-0/1 entry that saw no use for this long is dropped. */
        private const val DISCARD_SECONDS = 14 * 24 * 60 * 60
        /** Bound on the learned store. */
        private const val MAX_ENTRIES = 20000

        private const val FLAG_SUSPECT = 1
        /** The user said this word is meant (picked it as typed, undid its
         *  correction, added or imported it): never purged as a typo. */
        private const val FLAG_CONFIRMED = 2

        /** A dictionary word one neighbouring key away needs only to be this
         *  common for an unknown word to count as its typo... */
        private const val TYPO_KEY_FREQ = 4
        /** ...one added or missed letter away, this common. */
        private const val TYPO_EDIT_FREQ = 30

        private const val HEADER = "#hk-words v2"

        /** Context key for the first word of a message. */
        private const val START = "<s>"

        fun now(): Int = (System.currentTimeMillis() / 1000L).toInt()

        /**
         * Number of words a user would see as "learned" in a dict file,
         * without loading the language. Understands both file formats.
         */
        fun countVisible(f: File): Int {
            var n = 0
            var v2 = false
            try {
                f.forEachLine { line ->
                    if (line.startsWith("#")) { if (line == HEADER) v2 = true; return@forEachLine }
                    val p = line.split('\t')
                    if (p.isEmpty() || p[0].isBlank()) return@forEachLine
                    val lvl = if (v2) p.getOrNull(1)?.toIntOrNull() ?: 0
                    else legacyLevel(p.getOrNull(1)?.trim()?.toIntOrNull() ?: 1)
                    if (lvl >= VISIBLE) n++
                }
            } catch (_: Exception) {
            }
            return n
        }

        /** Map an old repeat count onto the level scale. */
        private fun legacyLevel(count: Int): Int = when {
            count >= 50 -> EXPLICIT
            count >= 6 -> 4
            count >= 3 -> VISIBLE
            else -> 1
        }
    }

    /** What the user did that is evidence for a word. */
    enum class Signal {
        /** Typed and kept: committed with a space or punctuation and still
         *  in the text after the user moved on. */
        TYPED,
        /** Tapped the typed word itself on the suggestion strip. */
        PICKED_TYPED,
        /** Undid an autocorrection to get this word back. */
        REVERTED,
        /** A word already learned was used again (picked or typed). */
        USED
    }

    /** A learned word's history. [ts] is the last time it was seen, in
     *  seconds; [hits] counts occasions toward the next level for suspects. */
    private class Entry(var level: Int, var hits: Int, var ts: Int, var flags: Int) {
        val suspect get() = (flags and FLAG_SUSPECT) != 0
        val confirmed get() = (flags and FLAG_CONFIRMED) != 0
        val blocked get() = level == BLOCKED
    }

    /** A scored suggestion candidate. */
    data class Cand(
        val word: String, val score: Int, val exact: Boolean, val sameLen: Boolean,
        /** Edit cost of the match; about 1.0 is one clear slip. */
        val cost: Float = 0f,
        /** In the bundled dictionary. Only these may replace a typed word on
         *  their own: a word only the user taught never auto-corrects. */
        val static: Boolean = true,
        /** Characters the candidate adds past what was typed (a completion). */
        val extra: Int = 0,
        /** Frequency on the log scale (≈40 points per factor e). */
        val freq: Int = 0
    )

    private val learned = HashMap<String, Entry>()
    private var seeds: List<String> = emptyList()   // frequency order, high → low
    private var seedFreq: IntArray = IntArray(0)    // parallel corpus frequencies
    private var seedSet: Lexicon = Lexicon(emptyArray(), IntArray(0), IntArray(0))

    /**
     * The dictionary in code-unit order with each word's frequency. Doubles
     * as the membership test (binary search: with a quarter of a million
     * words per language, a HashSet's per-entry nodes cost tens of megabytes
     * across the enabled languages) and as the flat trie [suggestSmart]
     * walks.
     */
    private class Lexicon(val words: Array<String>, val freq: IntArray, val rank: IntArray) {
        val size get() = words.size
        fun contains(w: String): Boolean = java.util.Arrays.binarySearch(words, w) >= 0

        /** The word's corpus frequency, 0 when it is not in the dictionary. */
        fun freqOf(w: String): Int {
            val p = java.util.Arrays.binarySearch(words, w)
            return if (p >= 0) freq[p] else 0
        }

        /** First index in [from, to) whose word is >= [key]. */
        fun lowerBound(key: String, from: Int, to: Int): Int {
            var a = from
            var b = to
            while (a < b) {
                val mid = (a + b) ushr 1
                if (words[mid] < key) a = mid + 1 else b = mid
            }
            return a
        }
    }
    /**
     * The user's own word sequences: context ("w" / "w2 w1" / "w3 w2 w1",
     * or [START] for the beginning of a message) → next word → count. Up
     * to four words in a row, like Samsung's dynamic model (order 4).
     */
    private val bigrams = HashMap<String, HashMap<String, Int>>()

    /**
     * The temporary model (Samsung's TDM): words committed in the current
     * text field, offered again at once in the same session. It is never
     * saved — what is learned for good comes from the text that survives
     * ([observe]) — so a slip shows up for a moment and then is gone.
     */
    private val session = HashMap<String, Int>()

    /** Typed words whose auto-correction the user took back: never again. */
    private val revoked = java.util.Collections.synchronizedSet(HashSet<String>())
    private var loaded = false
    /**
     * The dictionary is in memory. Calls from the UI thread check this first
     * and never queue behind a load in progress: a keyboard opening while the
     * dictionaries were still loading used to freeze until they finished.
     */
    @Volatile private var ready = false

    /** True once the dictionary is loaded (no call will wait for it). */
    val isReady: Boolean get() = ready
    private var dirty = false

    private fun wordFile(): File = File(context.filesDir, "dict_$langCode.txt")
    private fun bigramFile(): File = File(context.filesDir, "bigram_$langCode.txt")
    private fun revokedFile(): File = File(context.filesDir, "revoked_$langCode.txt")

    /** Parse everything up front (call from a background thread) so the
     *  first keystroke doesn't pay the decompression cost. */
    @Synchronized
    fun preload() {
        ensureLoaded()
    }

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        try {
            val stream = try {
                XZInputStream(context.assets.open("dict/$langCode.txt.xz"))
            } catch (_: Exception) {
                context.assets.open("dict/$langCode.txt")
            }
            val ws = ArrayList<String>(250000)
            var fs = IntArray(250000)
            stream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val idx = line.indexOf('\t')
                    if (idx > 0) {
                        if (ws.size == fs.size) fs = fs.copyOf(fs.size * 2)
                        fs[ws.size] = line.substring(idx + 1).toIntOrNull() ?: 1
                        ws.add(line.substring(0, idx))
                    } else {
                        val w = line.trim()
                        if (w.isNotEmpty()) {
                            if (ws.size == fs.size) fs = fs.copyOf(fs.size * 2)
                            fs[ws.size] = 1
                            ws.add(w)
                        }
                    }
                }
            }
            ws.trimToSize()
            seeds = ws
            seedFreq = fs.copyOf(ws.size)
            // Lexicographic copy for the trie walk. Sorting the strings
            // themselves and then finding each word's slot by binary search
            // allocates nothing per word; sorting boxed indices with a
            // comparator made a quarter of a million objects per language,
            // and the garbage collector paid for it while the keyboard opened.
            val sorted = ws.toTypedArray()
            java.util.Arrays.sort(sorted)
            val lf = IntArray(sorted.size)
            val rank = IntArray(sorted.size)
            val set = BooleanArray(sorted.size)
            for (i in ws.indices) {
                val p = java.util.Arrays.binarySearch(sorted, ws[i])
                // a repeated word keeps its first (most frequent) line
                if (p >= 0 && !set[p]) { lf[p] = fs[i]; rank[p] = i; set[p] = true }
            }
            seedSet = Lexicon(sorted, lf, rank)
        } catch (_: Exception) {
            seeds = emptyList()
            seedFreq = IntArray(0)
            seedSet = Lexicon(emptyArray(), IntArray(0), IntArray(0))
        }
        // the learned file is read after the dictionary: migrating an old
        // file needs the typo test, which needs the dictionary
        try {
            val f = wordFile()
            if (f.exists()) readWordFile(f)
        } catch (_: Exception) {
        }
        if (forgetOld()) dirty = true
        if (purgeTypos()) dirty = true
        try {
            val f = bigramFile()
            if (f.exists()) {
                f.forEachLine { line ->
                    val parts = line.split('\t')
                    if (parts.size == 3) {
                        val c = parts[2].toIntOrNull() ?: 1
                        bigrams.getOrPut(parts[0]) { HashMap() }[parts[1]] = c
                    }
                }
            }
        } catch (_: Exception) {
        }
        try {
            val f = revokedFile()
            if (f.exists()) f.forEachLine { if (it.isNotBlank()) revoked.add(it.trim()) }
        } catch (_: Exception) {
        }
        ready = true
    }

    private fun readWordFile(f: File) {
        var v2 = false
        val t = now()
        f.forEachLine { line ->
            if (line.startsWith("#")) {
                if (line == HEADER) v2 = true
                return@forEachLine
            }
            val p = line.split('\t')
            val w = p[0].trim()
            if (w.isEmpty()) return@forEachLine
            if (v2) {
                val lvl = p.getOrNull(1)?.toIntOrNull() ?: 1
                val hits = p.getOrNull(2)?.toIntOrNull() ?: 0
                val ts = p.getOrNull(3)?.toIntOrNull() ?: t
                val fl = p.getOrNull(4)?.toIntOrNull() ?: 0
                learned[w] = Entry(lvl, hits, ts, fl)
            } else {
                // old "word<TAB>count" file: keep what was trusted, and give
                // everything a fresh timestamp so nothing vanishes at once
                val lvl = legacyLevel(p.getOrNull(1)?.trim()?.toIntOrNull() ?: 1)
                val fl = if (lvl < EXPLICIT && looksLikeTypoRaw(w)) FLAG_SUSPECT else 0
                // a suspect from the old count-only days starts over at the
                // bottom: it has to earn its place under the new rules
                learned[w] = Entry(if (fl != 0) minOf(lvl, 1) else lvl, 0, t, fl)
                dirty = true
            }
        }
    }

    /**
     * The forgetting curve: lower unused words one level per [DECAY_SECONDS]
     * and drop entries that never got off the ground. Returns true if
     * anything changed.
     */
    private fun forgetOld(): Boolean {
        val t = now()
        var changed = false
        val it = learned.entries.iterator()
        while (it.hasNext()) {
            val (_, e) = it.next()
            if (e.level >= EXPLICIT || e.blocked) continue
            val idle = t - e.ts
            if (idle <= 0) continue
            if (e.level <= 1 && idle > DISCARD_SECONDS) {
                it.remove(); changed = true; continue
            }
            val steps = idle / DECAY_SECONDS
            if (steps > 0) {
                e.level -= steps
                e.ts += steps * DECAY_SECONDS
                e.hits = 0
                changed = true
                if (e.level <= 0) it.remove()
            }
        }
        return changed
    }

    private fun isVisible(e: Entry?): Boolean = e != null && e.level >= VISIBLE
    private fun isTrusted(e: Entry?): Boolean = e != null && e.level >= TRUSTED

    /**
     * Words not worth learning from typing at all: digits mixed in, letters
     * from two scripts, or one letter held down ("هههههه", "nooooo").
     */
    private fun learnable(w: String): Boolean {
        if (w.length < 2 || w.length > 32) return false
        if (w.any { it.isDigit() }) return false
        if (!w.all { it.isLetter() || it == '‌' || it == '\'' || it == '-' }) return false
        var latin = false
        var other = false
        for (ch in w) if (ch.isLetter()) { if (ch < 'ɐ') latin = true else other = true }
        if (latin && other) return false
        var run = 1
        for (i in 1 until w.length) {
            run = if (w[i] == w[i - 1]) run + 1 else 1
            if (run >= 3) return false
        }
        return true
    }

    /**
     * May typing alone teach this word? Not when it is one slip away from a
     * common dictionary word ("هغخ" next to "هغه", "خپلع" next to "خپله"),
     * and not a two-letter word: those are the shapes fast typing produces
     * by the hundred, and a typo once learned is a word the keyboard stops
     * correcting. AOSP's keyboard likewise only learns words it considers
     * valid. Such a word is learned only when the user says so — picks it
     * as typed on the strip, undoes its correction, or adds it.
     */
    private fun autoLearnable(w: String): Boolean =
        learnable(w) && w.length >= 3 && !looksLikeTypoRaw(w)

    /**
     * Remove typos learned before the rule above existed: words one slip
     * from a common word (or of two letters) that the user never confirmed.
     * Sequences that end in a removed word go with them.
     */
    private fun purgeTypos(): Boolean {
        val gone = HashSet<String>()
        val it = learned.entries.iterator()
        while (it.hasNext()) {
            val (w, e) = it.next()
            if (e.blocked || e.confirmed || e.level >= EXPLICIT) continue
            if (w.length < 3 || looksLikeTypoRaw(w)) { gone.add(w); it.remove() }
        }
        if (gone.isEmpty()) return false
        val keys = bigrams.keys.iterator()
        while (keys.hasNext()) {
            val m = bigrams[keys.next()] ?: continue
            m.keys.removeAll(gone)
            if (m.isEmpty()) keys.remove()
        }
        return true
    }

    /**
     * How strongly the user's own word sequences expect [word] after
     * [context], on the log-frequency scale (0 when they never wrote it
     * there). The decoder's language-model half: "هغه" after "زه" when that
     * is how this user writes.
     */
    @Synchronized
    fun sequenceBonus(context: List<String>, word: String): Int {
        ensureLoaded()
        val ctx = context.takeLast(3)
        var best = 0
        val keys = if (ctx.isEmpty()) listOf(START) else (ctx.size downTo 1).map { ctx.takeLast(it).joinToString(" ") }
        for ((i, k) in keys.withIndex()) {
            val c = bigrams[k]?.get(word) ?: continue
            if (c < 2) continue
            // longer contexts are stronger evidence
            val b = ((ln(1.0 + c) * 30.0).toInt() + (keys.size - 1 - i) * 10).coerceAtMost(110)
            if (b > best) best = b
        }
        return best
    }

    /**
     * Record evidence for a word the user kept — see the class comment.
     *
     * @param suspect the decoder had a confident correction for it when it
     *   was committed, i.e. the keyboard thought it was a typo.
     */
    /** Never waits for the dictionary to load: called on the UI thread. */
    fun observe(word: String, signal: Signal, suspect: Boolean = false) {
        if (!ready) return
        observeLocked(word, signal, suspect)
    }

    @Synchronized
    private fun observeLocked(word: String, signal: Signal, suspect: Boolean) {
        if (!learnable(word)) return
        ensureLoaded()
        val t = now()
        val e = learned[word]
        if (e != null && e.blocked) return            // the user removed it
        if (e != null && e.level >= EXPLICIT) { e.ts = t; dirty = true; return }
        // a dictionary word needs no learning; the strip already knows it
        if (e == null && seedSet.contains(word)) return

        val typing = signal == Signal.TYPED || signal == Signal.USED
        // a typo-shaped word is never learned (or raised) by typing alone
        if (typing && (e == null || !e.confirmed) && !autoLearnable(word)) return
        val entry = e ?: Entry(0, 0, t - OCCASION_SECONDS - 1,
            if (suspect) FLAG_SUSPECT else 0).also { learned[word] = it }
        when (signal) {
            Signal.PICKED_TYPED, Signal.REVERTED -> {
                // the user said in so many words that this is what they mean
                entry.flags = (entry.flags and FLAG_SUSPECT.inv()) or FLAG_CONFIRMED
                entry.level = maxOf(entry.level + 1, VISIBLE).coerceAtMost(MAX_LEVEL)
                entry.hits = 0
            }
            Signal.TYPED, Signal.USED -> {
                if (t - entry.ts >= OCCASION_SECONDS) {
                    if (entry.suspect) {
                        entry.hits++
                        if (entry.hits >= 2) { entry.level++; entry.hits = 0 }
                    } else {
                        entry.level++
                    }
                    entry.level = entry.level.coerceAtMost(MAX_LEVEL)
                }
            }
        }
        entry.ts = t
        dirty = true
    }

    /** The user hand-added this word; trust it immediately and for good. */
    @Synchronized
    fun learnExplicit(word: String) {
        if (word.isEmpty() || word.length > 32) return
        ensureLoaded()
        learned[word] = Entry(EXPLICIT, 0, now(), FLAG_CONFIRMED)
        dirty = true
        save()
    }

    /**
     * Withdraw evidence: the user deleted the word they just typed, or
     * swapped it for a suggestion. One step down, and it becomes a suspect,
     * so a word that keeps getting fixed can never climb back easily.
     */
    /** Never waits for the dictionary to load: called on the UI thread. */
    fun penalize(word: String) {
        if (!ready) return
        penalizeLocked(word)
    }

    @Synchronized
    private fun penalizeLocked(word: String) {
        ensureLoaded()
        val e = learned[word] ?: return
        if (e.level >= EXPLICIT || e.blocked) return
        e.level -= 1
        e.hits = 0
        e.flags = e.flags or FLAG_SUSPECT
        if (e.level <= 0) learned.remove(word)
        dirty = true
    }

    /** Kept for callers of the old API. */
    @Synchronized
    fun unlearnRecent(word: String) = penalize(word)

    /** True when the decoder would show this learned word. */
    /** Never waits for the dictionary to load: called on the UI thread. */
    fun isLearnedVisible(word: String): Boolean {
        if (!ready) return false
        return isLearnedVisibleLocked(word)
    }

    @Synchronized
    private fun isLearnedVisibleLocked(word: String): Boolean {
        ensureLoaded()
        return isVisible(learned[word])
    }

    /**
     * True when a single slip explains the word as a common dictionary word.
     * Deliberately strict — one substitution, insertion, deletion or swap
     * against a word of real corpus frequency.
     */
    /** Never waits for the dictionary to load: called on the UI thread. */
    fun looksLikeTypo(word: String): Boolean {
        if (!ready) return false
        return looksLikeTypoLocked(word)
    }

    @Synchronized
    private fun looksLikeTypoLocked(word: String): Boolean {
        ensureLoaded()
        return looksLikeTypoRaw(word)
    }

    private fun looksLikeTypoRaw(word: String): Boolean = intendedWord(word) != null

    /** Keys next to each other on this language's layout (and shifted
     *  pairs): the letters a fast thumb swaps for one another. */
    private val neighbours: Map<Char, Set<Char>> by lazy {
        try { Layouts.confusionMap(Layouts.byCode(langCode)) } catch (_: Exception) { emptyMap() }
    }

    /**
     * The dictionary word [word] is most likely a slip for, or null — judged
     * the way a touch keyboard's spatial model sees slips, not by bare edit
     * distance:
     *
     *  - a key next to the intended one ("هغخ" / "هغه": خ sits beside ه),
     *    anywhere in the word, the last letter included;
     *  - two letters swapped;
     *  - an extra letter inside the word, or a doubled one;
     *  - a letter missed inside the word.
     *
     * A different or extra LAST letter is not counted as a slip: in Pashto,
     * Dari and Urdu that is where words inflect ("تاریخ" / "تاریخو"), so it
     * would brand real words as typos. Bare edit distance also called any
     * word a typo that happened to be one letter from a common one.
     */
    private fun intendedWord(word: String): String? {
        val w = word.lowercase()
        val n = w.length
        if (n < 3 || seedSet.contains(w)) return null
        val lex = seedSet
        fun strong(v: String) = v != w && lex.freqOf(v) >= TYPO_KEY_FREQ
        fun weak(v: String) = v != w && lex.freqOf(v) >= TYPO_EDIT_FREQ
        // a neighbouring key
        for (i in 0 until n) {
            for (c in neighbours[w[i]] ?: continue) {
                val v = w.substring(0, i) + c + w.substring(i + 1)
                if (strong(v)) return v
            }
        }
        // two letters swapped
        for (i in 0 until n - 1) {
            if (w[i] == w[i + 1]) continue
            val v = w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2)
            if (strong(v)) return v
        }
        // an extra letter inside (or a doubled one at the end)
        for (i in 0 until n) {
            if (i == n - 1 && w[n - 1] != w[n - 2]) continue
            val v = w.removeRange(i, i + 1)
            if (weak(v)) return v
        }
        // a letter missed inside
        val letters = neighbours.keys
        for (i in 1 until n) {
            for (c in letters) {
                val v = w.substring(0, i) + c + w.substring(i)
                if (weak(v)) return v
            }
        }
        return null
    }

    // ------------------------------------------------- dictionary cleanup
    /**
     * Learned words that are one slip away from a common dictionary word and
     * were never confirmed by hand. The settings screen offers to remove
     * them in bulk.
     */
    @Synchronized
    fun suspiciousLearned(): List<String> {
        ensureLoaded()
        return learned.entries
            .filter { (w, e) -> !e.blocked && e.level < EXPLICIT && (e.suspect || looksLikeTypo(w)) }
            .map { it.key }
            .sorted()
    }

    /** Learned words the user can see, with their level, strongest first. */
    @Synchronized
    fun learnedWords(): List<Pair<String, Int>> {
        ensureLoaded()
        return learned.entries
            .filter { isVisible(it.value) }
            .sortedByDescending { it.value.level }
            .map { it.key to it.value.level }
    }

    @Synchronized
    fun forgetAll(words: Collection<String>) {
        ensureLoaded()
        var any = false
        for (w in words) if (learned.remove(w) != null) any = true
        if (any) { dirty = true; save() }
    }


    /** Never waits for the dictionary to load: called on the UI thread. */
    fun learnBigram(prev: String, next: String) = learnSequence(listOf(prev), next)

    /**
     * Learn that [next] followed [context] (oldest word first; empty = the
     * start of a message). Every order from one word up to three words of
     * context is counted, so prediction can back off from the longest
     * context it has seen to the shortest.
     */
    fun learnSequence(context: List<String>, next: String) {
        if (!ready) return
        learnSequenceLocked(context, next)
    }

    @Synchronized
    private fun learnSequenceLocked(context: List<String>, next: String) {
        if (!learnable(next)) return
        // never teach a sequence ending in a typo the user did not confirm
        if (!seedSet.contains(next) && learned[next]?.confirmed != true &&
            !isVisible(learned[next]) && !autoLearnable(next)) return
        val ctx = context.takeLast(3)
        if (ctx.isEmpty()) {
            bump(START, next)
        } else {
            for (n in 1..ctx.size) bump(ctx.takeLast(n).joinToString(" "), next)
        }
        dirty = true
    }

    private fun bump(key: String, next: String) {
        val m = bigrams.getOrPut(key) { HashMap() }
        m[next] = (m[next] ?: 0) + 1
    }

    /** Session model: offer [word] again in this field right away. */
    fun sessionLearn(word: String) {
        if (ready) sessionLearnLocked(word)
    }

    /** True when [word] was committed in this field already. */
    fun inSession(word: String): Boolean = ready && synchronized(this) { session.containsKey(word) }

    @Synchronized
    private fun sessionLearnLocked(word: String) {
        if (!autoLearnable(word)) return
        if (learned[word]?.blocked == true) return
        if (seedSet.contains(word)) return
        session[word] = (session[word] ?: 0) + 1
    }

    /** A new field (or the text was learned for good): start a new session. */
    fun clearSession() {
        if (ready) synchronized(this) { session.clear() }
    }

    /** The user undid the auto-correction of [word]: never correct it again. */
    fun revoke(word: String) {
        if (word.isEmpty() || !revoked.add(word)) return
        val data = synchronized(revoked) { revoked.joinToString("\n") }
        Io.writer.execute { try { revokedFile().writeText(data) } catch (_: Exception) {} }
    }

    fun isRevoked(word: String): Boolean = revoked.contains(word)

    /**
     * The user removed this word from the strip. It is blocked rather than
     * just deleted, so typing it again does not quietly bring it back.
     */
    @Synchronized
    fun forget(word: String) {
        ensureLoaded()
        learned[word] = Entry(BLOCKED, 0, now(), 0)
        dirty = true
    }

    @Synchronized
    fun clearLearned() {
        ensureLoaded()
        learned.clear()
        bigrams.clear()
        session.clear()
        revoked.clear()
        Io.writer.execute { try { revokedFile().delete() } catch (_: Exception) {} }
        dirty = true
        save()
    }

    /** Ranking weight of a learned word, on the corpus-frequency scale. */
    private fun learnedFreq(e: Entry): Int =
        if (e.level >= EXPLICIT) 30000 else 200 * e.level * e.level

    /**
     * Prefix completions: learned words first (by level), then seeds —
     * which are already ordered by corpus frequency, so the most common
     * words of the language come first.
     */
    @Synchronized
    fun suggest(prefix: String, max: Int, useSeeds: Boolean): List<String> {
        if (prefix.isEmpty()) return emptyList()
        ensureLoaded()
        val out = ArrayList<String>()
        learned.entries
            .asSequence()
            .filter { isVisible(it.value) && it.key.startsWith(prefix) && it.key != prefix }
            .sortedByDescending { it.value.level }
            .take(max)
            .forEach { out.add(it.key) }
        if (useSeeds && out.size < max) {
            for (w in seeds) {
                if (out.size >= max) break
                if (w.startsWith(prefix) && w != prefix && !out.contains(w) &&
                    learned[w]?.blocked != true) out.add(w)
            }
        }
        return out
    }

    /** True when the word is an established dictionary word (any case). */
    /** Never waits for the dictionary to load: called on the UI thread. */
    fun contains(word: String): Boolean {
        if (!ready) return false
        return containsLocked(word)
    }

    @Synchronized
    private fun containsLocked(word: String): Boolean {
        ensureLoaded()
        if (isTrusted(learned[word]) || seedSet.contains(word)) return true
        val lc = word.lowercase()
        return lc != word && (isTrusted(learned[lc]) || seedSet.contains(lc))
    }

    /**
     * Layout-aware correction and completion.
     *
     * A weighted edit distance (substitute / insert / delete / transpose)
     * scored against a spatial model, then combined with word frequency —
     * how Gboard and Samsung rank candidates. Costs come from where the
     * finger ACTUALLY landed when we have it ([taps]), so a letter next to
     * the intended key is cheap and one across the keyboard is not.
     *
     * ## Why it stays fast with a quarter of a million words
     *
     * AOSP's keyboard walks a trie: words that share a beginning share the
     * work for it, and a whole branch is dropped the moment its beginning is
     * already too far from what was typed. The dictionary here is kept as a
     * sorted array, which is the same trie laid out flat — neighbours share
     * prefixes — so the walk keeps one DP column per character of the
     * current path, recomputes only the columns past the prefix it shares
     * with the previous word, and jumps over every word under a dead prefix
     * with a binary search. Most of the dictionary is never touched.
     *
     * @param taps per-typed-character alternatives with costs, from
     *   [SpatialModel.alternativesFor]; may be shorter than [typed] (or
     *   empty), in which case [confusable] supplies a flat fallback.
     */
    @Synchronized
    fun suggestSmart(
        typed: String,
        max: Int,
        useSeeds: Boolean,
        confusable: Map<Char, Set<Char>>,
        taps: List<List<Pair<Char, Float>>> = emptyList()
    ): List<Cand> {
        if (typed.isEmpty()) return emptyList()
        ensureLoaded()
        val q = Query(typed.lowercase(), confusable, taps)
        val top = TopK(max * 2)
        val starts = q.startChars()

        for ((w, e) in learned) {
            if (!isVisible(e)) continue
            if (!q.plausible(w) || w[0] !in starts) continue
            q.walkSingle(w)
            q.finalFor(w)?.let { (cost, bestJ) ->
                // learned words lead their ties, as they did when listed first
                val fs = freqScore(learnedFreq(e))
                top.offer(q.scoreOf(w, fs, cost, bestJ), Int.MAX_VALUE, w, cost,
                    w.length == q.n, seedSet.contains(w), w.length - bestJ, fs)
            }
        }
        // this field's own words, offered at once (never as a correction)
        for ((w, c) in session) {
            if (learned.containsKey(w) || !q.plausible(w) || w[0] !in starts) continue
            q.walkSingle(w)
            q.finalFor(w)?.let { (cost, bestJ) ->
                val fs = freqScore(learnedFreq(Entry(VISIBLE + c - 1, 0, 0, 0)))
                top.offer(q.scoreOf(w, fs, cost, bestJ),
                    Int.MAX_VALUE - 1, w, cost, w.length == q.n, false, w.length - bestJ, fs)
            }
        }
        if (useSeeds) {
            val lex = seedSet
            for (ch in starts) {
                val lo = lex.lowerBound(ch.toString(), 0, lex.size)
                val hi = lex.lowerBound((ch + 1).toString(), lo, lex.size)
                q.walkRange(lex, lo, hi) { k, cost, bestJ ->
                    val w = lex.words[k]
                    if (learned[w]?.blocked != true) {
                        val fs = freqScore(lex.freq[k])
                        top.offer(q.scoreOf(w, fs, cost, bestJ),
                            Int.MAX_VALUE - 2 - lex.rank[k], w, cost, w.length == q.n, true, w.length - bestJ, fs)
                    }
                }
            }
        }
        return top.sorted()
            .distinctBy { it.word }
            .take(max)
            .map { it.copy(word = recase(typed, it.word)) }
    }

    /**
     * Keeps the best [cap] candidates without allocating for the rest.
     * Ranked by score, then by [order] (higher first), so equal scores still
     * come out in dictionary-frequency order whatever order the walk found
     * them in.
     */
    private class TopK(private val cap: Int) {
        private val keys = LongArray(cap)
        private val scores = IntArray(cap)
        private val words = arrayOfNulls<String>(cap)
        private val costs = FloatArray(cap)
        private val same = BooleanArray(cap)
        private val static = BooleanArray(cap)
        private val extra = IntArray(cap)
        private val freqs = IntArray(cap)
        private var size = 0
        private var minAt = 0

        fun offer(score: Int, order: Int, w: String, cost: Float, sameLen: Boolean,
                  isStatic: Boolean, ext: Int, fs: Int) {
            val key = (score.toLong() shl 32) or (order.toLong() and 0xFFFFFFFFL)
            val at = if (size < cap) size++ else {
                if (key <= keys[minAt]) return
                minAt
            }
            keys[at] = key; scores[at] = score; words[at] = w; costs[at] = cost; same[at] = sameLen
            static[at] = isStatic; extra[at] = ext; freqs[at] = fs
            if (size == cap) {
                var m = 0
                for (i in 1 until size) if (keys[i] < keys[m]) m = i
                minAt = m
            }
        }

        fun sorted(): List<Cand> = (0 until size)
            .sortedByDescending { keys[it] }
            .map { Cand(words[it]!!, scores[it], costs[it] < 0.001f, same[it], costs[it], static[it], extra[it], freqs[it]) }
    }

    /**
     * One typed word, ready to be matched: per-position substitution costs
     * as flat arrays (a Map<Char, Float> boxed a Character for every Arabic-
     * script cell), and the DP columns of the current dictionary path.
     *
     * Column j holds, for every i, the cost of aligning the first i typed
     * characters with the first j characters of the word. Only a diagonal
     * band |i - j| <= slack is live: every length mismatch costs an insert
     * or a delete, so cells outside it can never come in under budget.
     */
    private class Query(
        val typed: String,
        confusable: Map<Char, Set<Char>>,
        taps: List<List<Pair<Char, Float>>>
    ) {
        val n = typed.length
        val budget = when {
            n <= 2 -> 0
            n <= 4 -> 1
            n <= 7 -> 2
            else -> 3
        }
        private val maxCost = budget.toFloat()
        private val slack = budget + 1
        /** The walk never goes deeper than the typed text can reach. */
        private val depth = n + slack
        private val subChars = arrayOfNulls<CharArray>(n)
        private val subVals = arrayOfNulls<FloatArray>(n)
        private val cols = Array(depth + 1) { FloatArray(n + 1) }
        private val colMin = FloatArray(depth + 1)
        private val bestAt = FloatArray(depth + 1)
        private val bestJAt = IntArray(depth + 1)
        /** First typed position whose column counts as "the word may end here". */
        private val lo = if (n - slack > 1) n - slack else 1

        // the path currently held in [cols]
        private var path: String = ""
        private var pathDepth = 0
        /** Depth where the path stopped: nothing deeper can help. */
        private var frozen = Int.MAX_VALUE

        init {
            for (i in 0 until n) {
                val m = LinkedHashMap<Char, Float>()
                m[typed[i]] = 0f
                val alts = taps.getOrNull(i)
                if (alts != null) {
                    for ((ch, c) in alts) {
                        val lc = ch.lowercaseChar()
                        val prev = m[lc]
                        if (prev == null || c < prev) m[lc] = c
                    }
                } else {
                    confusable[typed[i]]?.forEach { ch ->
                        val lc = ch.lowercaseChar()
                        if (!m.containsKey(lc)) m[lc] = FALLBACK_SUB
                    }
                }
                subChars[i] = m.keys.toCharArray()
                subVals[i] = m.values.toFloatArray()
            }
            for (i in 0..n) cols[0][i] = if (i <= slack + 1) i * INS_COST else INF
            colMin[0] = 0f
            bestAt[0] = INF
            bestJAt[0] = 0
        }

        /** Letters a match may start with: the typed first letter and its
         *  neighbours, or the second one (an extra letter typed in front),
         *  in both cases. */
        fun startChars(): Set<Char> {
            val s = HashSet<Char>()
            for (c in subChars[0]!!) { s.add(c); s.add(c.uppercaseChar()) }
            if (n >= 2) for (c in subChars[1]!!) { s.add(c); s.add(c.uppercaseChar()) }
            return s
        }

        fun plausible(w: String): Boolean {
            val m = w.length
            if (m == 0 || m + budget < n || m > n + 12) return false
            return !w.equals(typed, ignoreCase = true)
        }

        private fun sub(i: Int, c: Char): Float {
            val cs = subChars[i]!!
            for (k in cs.indices) if (cs[k] == c) return subVals[i]!![k]
            return MISMATCH
        }

        /** Fill column j for character [c] (and [cp] before it) of the path. */
        private fun column(j: Int, c: Char, cp: Char) {
            val col = cols[j]
            val pc = cols[j - 1]
            val ppc = if (j >= 2) cols[j - 2] else null
            col[0] = j * DEL_COST
            var mn = col[0]
            for (i in 1..n) {
                if (i - j > slack || j - i > slack) { col[i] = INF; continue }
                var best = pc[i - 1] + sub(i - 1, c)
                val ins = col[i - 1] + INS_COST   // typed char not in the word
                if (ins < best) best = ins
                val del = pc[i] + DEL_COST        // word char the user missed
                if (del < best) best = del
                if (ppc != null && i > 1 && typed[i - 1] == cp && typed[i - 2] == c) {
                    val tr = ppc[i - 2] + TRANSPOSE_COST
                    if (tr < best) best = tr
                }
                col[i] = best
                if (best < mn) mn = best
            }
            colMin[j] = mn
            // the typed text may stop anywhere in the word (completion)
            val end = if (j >= lo) col[n] else INF
            if (end < bestAt[j - 1]) { bestAt[j] = end; bestJAt[j] = j }
            else { bestAt[j] = bestAt[j - 1]; bestJAt[j] = bestJAt[j - 1] }
        }

        /**
         * Extend the held path to [w], reusing the columns of the prefix it
         * shares with the previous word. Returns the depth reached.
         */
        private fun extend(w: String): Int {
            var d = 0
            val lim = minOf(pathDepth, w.length)
            while (d < lim && w[d] == path[d]) d++
            if (frozen <= d) return frozen   // shares a prefix that already ended the walk
            frozen = Int.MAX_VALUE
            val target = minOf(w.length, depth)
            var j = d
            while (j < target) {
                j++
                column(j, w[j - 1].lowercaseChar(), if (j >= 2) w[j - 2].lowercaseChar() else ' ')
                if (colMin[j] > maxCost) { frozen = j; break }
            }
            path = w
            pathDepth = j
            return j
        }

        /** Walk one word on its own (learned words: no shared order). */
        fun walkSingle(w: String) {
            pathDepth = 0
            frozen = Int.MAX_VALUE
            extend(w)
        }

        /** Cost and alignment end for the word just walked, or null. */
        fun finalFor(w: String): Pair<Float, Int>? {
            val j = minOf(pathDepth, minOf(w.length, depth))
            val c = bestAt[j]
            return if (c > maxCost) null else c to bestJAt[j]
        }

        /**
         * Walk every word in [lo, hi) of the sorted dictionary, calling
         * [hit] for each one within budget.
         */
        fun walkRange(lex: Lexicon, lo: Int, hi: Int, hit: (Int, Float, Int) -> Unit) {
            pathDepth = 0
            path = ""
            frozen = Int.MAX_VALUE
            var k = lo
            while (k < hi) {
                val w = lex.words[k]
                val j = extend(w)
                val stopped = frozen == j
                val end = minOf(j, minOf(w.length, depth))
                val cost = bestAt[end]
                if (stopped && cost > maxCost) {
                    // nothing under this prefix can match: jump past it
                    k = lex.lowerBound(w.substring(0, j) + '￿', k + 1, hi)
                    continue
                }
                if (cost <= maxCost && plausible(w)) hit(k, cost, bestJAt[end])
                k++
            }
        }

        fun scoreOf(w: String, freq: Int, cost: Float, bestJ: Int): Int {
            val m = w.length
            // One scale for everything, the way a probabilistic decoder ranks:
            // log-frequency (40 points per factor e) minus what the match
            // costs. A slip costs ~80 per unit (an everyday slip is ~7x less
            // likely than none), so "teh" offers the common "the" before the
            // rare exact completion "tehran"; an exact prefix still gets a
            // head start, since the user is usually mid-word.
            var s = 10000 + freq - (cost * 80f).toInt()
            if (cost < 0.001f) s += 100
            // prefer finishing the word soon over a long completion
            s -= (m - bestJ) * 6
            s -= (m - n).coerceAtLeast(0) * 2
            return s
        }
    }

    /**
     * How unlikely it is that the user meant [word] when they typed [typed]
     * and ended the word — the measure the auto-replace decision weighs,
     * modelled on how Samsung's touch model (KPM) and wildcards see slips:
     *
     *  - a key next to the intended one, a missed letter, an extra letter
     *    or two swapped letters are everyday slips;
     *  - a letter from across the keyboard is rare ([FAR_SUB]);
     *  - letters missing at the END are unlikely once the user has ended
     *    the word with space ([END_DEL], Fluency's prefix probability).
     *
     * Whole-word weighted Damerau-Levenshtein; [taps] / [confusable] give
     * the per-position neighbour costs, as in [suggestSmart].
     */
    /** One way of reading a typed word as [word]: what it costs, how many
     *  letters it adds after the typed ones (a completion), and whether it
     *  stays within the slip limits. */
    class Reading(val cost: Float, val completion: Int, val withinLimits: Boolean)

    fun replaceReading(
        typed: String, word: String,
        confusable: Map<Char, Set<Char>>,
        taps: List<List<Pair<Char, Float>>> = emptyList()
    ): Reading {
        val t = typed.lowercase()
        val w = word.lowercase()
        val n = t.length
        val m = w.length
        fun sub(i: Int, c: Char): Float {
            if (t[i] == c) return 0f
            taps.getOrNull(i)?.let { alts ->
                for ((ch, cost) in alts) if (ch.lowercaseChar() == c) return cost
                return FAR_SUB
            }
            return if (confusable[t[i]]?.any { it.lowercaseChar() == c } == true) FALLBACK_SUB else FAR_SUB
        }
        // cost, plus the slips taken on the cheapest path, packed per cell:
        // extra letters, missed letters, swaps, wrong letters
        val d = Array(n + 1) { FloatArray(m + 1) }
        val ops = Array(n + 1) { LongArray(m + 1) }
        // the first letter is the one users get right most often (a decoder's
        // usual prior), so a missed or extra FIRST letter costs more
        for (i in 0..n) { d[i][0] = if (i == 0) 0f else AC_EDGE + (i - 1) * AC_INS; ops[i][0] = i * OP_INS }
        for (j in 1..m) {
            d[0][j] = if (n == 0) j * END_DEL else AC_EDGE + (j - 1) * AC_DEL
            ops[0][j] = j * (if (n == 0) OP_END else OP_DEL)
        }
        for (i in 1..n) for (j in 1..m) {
            val sc = sub(i - 1, w[j - 1])
            var best = d[i - 1][j - 1] + sc
            var op = ops[i - 1][j - 1] + if (sc > 0f) OP_SUB else 0L
            // an extra letter; cheap when it repeats the one before it
            val ins = d[i - 1][j] + when {
                i > 1 && t[i - 1] == t[i - 2] -> AC_DOUBLE
                // a stray key just before space is rarer than a near miss
                // on the last letter ("خپلع" is "خپله", not "خپل" + ع)
                i == n -> AC_INS_END
                else -> AC_INS
            }
            if (ins < best) { best = ins; op = ops[i - 1][j] + OP_INS }
            // a word letter the user did not type; past the last typed
            // letter that is a completion, not a slip
            val end = i == n
            val del = d[i][j - 1] + when {
                end -> END_DEL
                j > 1 && w[j - 1] == w[j - 2] -> AC_DOUBLE
                else -> AC_DEL
            }
            if (del < best) { best = del; op = ops[i][j - 1] + if (end) OP_END else OP_DEL }
            if (i > 1 && j > 1 && t[i - 1] == w[j - 2] && t[i - 2] == w[j - 1]) {
                val tr = d[i - 2][j - 2] + AC_SWAP
                if (tr < best) { best = tr; op = ops[i - 2][j - 2] + OP_SWAP }
            }
            d[i][j] = best
            ops[i][j] = op
        }
        // Samsung's limits for a typo fix: at most one extra letter, one
        // missed letter and one swap, and two wrong letters. Beyond that the
        // reading is far-fetched, whatever the sum says.
        val o = ops[n][m]
        val slips = (o and 0xFF) + ((o shr 8) and 0xFF) + ((o shr 16) and 0xFF) + ((o shr 24) and 0xFF)
        // and in all, two slips in a short word, three in a long one
        val over = (o and 0xFF) > 1 || ((o shr 8) and 0xFF) > 1 ||
            ((o shr 16) and 0xFF) > 1 || ((o shr 24) and 0xFF) > 2 ||
            slips > (if (n <= 6) 2 else 3)
        return Reading(d[n][m] + if (over) BEYOND_LIMITS else 0f, ((o shr 32) and 0xFF).toInt(), !over)
    }

    /** Matching is case-insensitive; give the suggestion the user's case:
     *  "Hel" → "Hello", "HEL" → "HELLO", "hel" → "hello". */
    private fun recase(typed: String, w: String): String {
        val first = typed.first()
        if (!first.isUpperCase()) return w
        return if (typed.length > 1 && typed.none { it.isLowerCase() })
            w.uppercase()
        else
            w.replaceFirstChar { it.titlecase() }
    }

    /**
     * Corpus frequencies span 1 … ~1,000,000, so they are folded onto a log
     * scale (≈ 0–550). One log-unit step (~40 points) weighs the same as one
     * extra character of completion length, keeping very common words ahead
     * without ever outranking an exact match with an error match.
     */
    private fun freqScore(c: Int): Int = (ln(1.0 + c) * 40.0).toInt()

    /**
     * Next-word prediction from the words before the cursor ([context],
     * oldest first; empty = a new message). The user's own sequences come
     * first, longest matching context first (three words, then two, then
     * one — back-off); a pair has to have been seen twice before it is
     * offered, Samsung's frequency threshold. The most common words of the
     * language fill the remaining slots.
     */
    @Synchronized
    fun suggestNext(context: List<String>, max: Int, useSeeds: Boolean): List<String> {
        ensureLoaded()
        val out = ArrayList<String>()
        val ctx = context.takeLast(3)
        val keys = if (ctx.isEmpty()) listOf(START)
            else (ctx.size downTo 1).map { ctx.takeLast(it).joinToString(" ") }
        for (k in keys) {
            if (out.size >= max) break
            bigrams[k]?.entries
                ?.filter { it.value >= 2 && learned[it.key]?.blocked != true }
                ?.sortedByDescending { it.value }
                ?.forEach { if (out.size < max && it.key !in out) out.add(it.key) }
        }
        // a new message with nothing learned yet: no guess beats an empty strip
        if (useSeeds && ctx.isNotEmpty() && out.size < max) {
            val prev = ctx.last()
            for (w in seeds) {
                if (out.size >= max) break
                // dictionary files may carry punctuation tokens ("." etc.);
                // never predict those as next words
                if (w != prev && !out.contains(w) && w.any { it.isLetter() }) out.add(w)
            }
        }
        return out
    }

    /**
     * Merge an imported plain-text word list ("word" or "word<TAB>count" per
     * line). Imported words are trusted at once — the user chose to bring
     * them in. Returns how many words were added.
     */
    @Synchronized
    fun importText(text: String): Int {
        ensureLoaded()
        val before = learned.size
        val t = now()
        for (line in text.lineSequence()) {
            val l = line.trim()
            if (l.isEmpty() || l.startsWith("#") || l.length > 48) continue
            val w = l.substringBefore('\t').trim()
            if (w.isEmpty() || w.length > 32) continue
            val n = l.substringAfter('\t', "").trim().toIntOrNull() ?: 0
            val lvl = if (n >= EXPLICIT || n >= 50) EXPLICIT else TRUSTED
            val e = learned[w]
            if (e == null || e.blocked || e.level < lvl) learned[w] = Entry(lvl, 0, t, FLAG_CONFIRMED)
        }
        dirty = true
        save()
        return learned.size - before
    }

    /** The learned words a user would recognise, as "word<TAB>level" lines
     *  that [importText] reads back. */
    @Synchronized
    fun exportText(): String {
        ensureLoaded()
        val sb = StringBuilder()
        for ((w, lvl) in learnedWords()) sb.append(w).append('\t').append(lvl).append('\n')
        return sb.toString()
    }

    /** Never waits for the dictionary to load: called on the UI thread. */
    fun save() {
        if (!ready || !dirty) return
        saveLocked()
    }

    @Synchronized
    private fun saveLocked() {
        if (!dirty) return
        dirty = false
        // snapshot on the caller's thread, write on the background thread so
        // saving never stalls the keyboard
        val words = try {
            val sb = StringBuilder(HEADER).append('\n')
            // keep the store bounded: strongest and most recent words first
            val entries = learned.entries
                .sortedWith(compareByDescending<Map.Entry<String, Entry>> { it.value.level }
                    .thenByDescending { it.value.ts })
                .take(MAX_ENTRIES)
            for ((w, e) in entries) {
                sb.append(w).append('\t').append(e.level).append('\t').append(e.hits)
                    .append('\t').append(e.ts).append('\t').append(e.flags).append('\n')
            }
            sb.toString()
        } catch (_: Exception) { null }
        val pairs = try {
            val sb = StringBuilder()
            var n = 0
            val all = ArrayList<Triple<String, String, Int>>()
            for ((w1, m) in bigrams) for ((w2, c) in m) all.add(Triple(w1, w2, c))
            all.sortByDescending { it.third }
            for ((w1, w2, c) in all) {
                sb.append(w1).append('\t').append(w2).append('\t').append(c).append('\n')
                if (++n >= 40000) break
            }
            sb.toString()
        } catch (_: Exception) { null }
        Io.writer.execute {
            try {
                if (words != null) wordFile().writeText(words)
            } catch (_: Exception) {
            }
            try {
                if (pairs != null) bigramFile().writeText(pairs)
            } catch (_: Exception) {
            }
        }
    }
}
