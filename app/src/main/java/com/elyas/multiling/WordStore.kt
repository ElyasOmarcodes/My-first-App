package com.elyas.multiling

import android.content.Context
import java.io.File

/**
 * What the keyboard knows about one language: its dictionary and language
 * model ([Lexicon]), and what this user has taught it. Fully offline.
 *
 * ## Reading what was typed
 *
 * [analyse] asks the [Decoder] which words the touches could stand for and
 * weighs each the way a speech recogniser does: how likely the word is here,
 * after the words before it, times how likely these slips are. The string
 * exactly as typed competes too, so a correction is only made when it is
 * clearly the better explanation. Auto-replacement never targets a word only
 * the user taught ([Cand.static]), and a correction the user undid goes on
 * the revoked list ([revoke]) and is never made again.
 *
 * ## Guessing the next word
 *
 * [predict] blends the user's own sequences — after three, two and one words
 * — with the language's. What the user wrote counts at once: a pair seen a
 * single time already outweighs the language's guess, and habits fade as new
 * ones form. Words that follow everything ("د", "the") are held back in
 * favour of words that belong here.
 *
 * ## How new words are learned
 *
 *  1. **It has to survive.** The keyboard does not learn a word when it is
 *     typed, only once the user has moved on and it is still in the text
 *     ([MultilingIME] holds the last few words back and checks).
 *  2. **It must not look like a slip.** If a dictionary word explains the
 *     string better than "a word we do not know", or it is two words with
 *     the space missed, typing it — however often — teaches nothing. The
 *     dictionaries are large enough that a real word rarely fails this; when
 *     one does, picking it on the strip, undoing its correction or adding it
 *     settles the matter.
 *  3. **Levels, not counts.** Each separate occasion raises a word one level;
 *     repeats within [OCCASION_SECONDS] are one occasion. It is offered from
 *     [VISIBLE] and trusted (no longer corrected) from [TRUSTED].
 *  4. **Forgetting.** Unused words lose a level every [DECAY_SECONDS]; one-off
 *     entries vanish after [DISCARD_SECONDS].
 *  5. **Removal sticks.** Deleting a word from the strip blocks it.
 */
class WordStore(private val context: Context, private val langCode: String) {

    companion object {
        // ---- the correction decision, in -ln units
        /** How likely the typed string is to be a word nobody told us about,
         *  as the count such a word would have had in the corpus. */
        private const val UNKNOWN = 1.1f
        /** ... more so where spelling is less settled and real words are
         *  missing from any dictionary more often. */
        private val UNSETTLED = mapOf("ps" to 1.3f, "ar" to 0.9f, "ur" to 0.4f)
        /** A dictionary word is what it says, unless it is hardly ever used
         *  and something overwhelmingly likelier is one slip away. */
        private const val RARE_BIAS = 3.6f
        private const val GHOST_BIAS = 1.8f
        /** Frequency byte up to which a known word counts as hardly used. */
        private const val RARE = 42
        /** How much better a correction must be than what was typed ... */
        private const val SURE = 2.2f
        /** ... and than the next best word. */
        private const val CLEAR = 0.6f
        /** Words the decoder hands over for weighing in context. */
        private const val POOL = 24
        /** Frequency byte of a word common enough to be half of a split. */
        private const val COMMON = 104
        private const val ONE_LETTER = 200
        /** Uses after which the user's sequences weigh as much as the
         *  language's, for one, two and three words of context. */
        private val SHY = floatArrayOf(1.2f, 0.8f, 0.6f)
        /** Weight of "belongs here" against plain likelihood. */
        private const val LIFT = 0.3f
        private const val MAX_LIFT = 5f
        /** A space missed between two words, or a letter hit in its place. */
        private const val NO_SPACE = 4.6f
        private const val WRONG_SPACE = 5.6f
        private const val GENITIVE = 2.0f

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
        /** Uses counted before all counts are halved. */
        private const val MAX_USES = 20000f
        /** Bound on the learned store. */
        private const val MAX_ENTRIES = 20000
        private const val MAX_PAIRS = 60000
        private fun round(c: Float): String = ((c * 100).toInt() / 100f).toString()

        private const val FLAG_SUSPECT = 1
        /** The user said this word is meant (picked it as typed, undid its
         *  correction, added or imported it): never purged as a typo. */
        private const val FLAG_CONFIRMED = 2

        /** v3: learned under the decoder's typo test. Older files are
         *  checked against it once. */
        private const val HEADER = "#hk-words v3"
        private const val HEADER_V2 = "#hk-words v2"

        /** Bump when the dictionary assets change. */
        private const val LEXICON_VERSION = 1

        /** Context key for the first word of a message. */
        private const val START = "<s>"
        /** Pseudo-context under which a word's overall use is counted. */
        private const val USES = "<u>"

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
                    if (line.startsWith("#")) { if (line == HEADER || line == HEADER_V2) v2 = true; return@forEachLine }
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

    /** A word the typed string may stand for. */
    class Cand(
        val word: String,
        /** Its likelihood here, slips and all (-∞ … 0). */
        val score: Float,
        /** Price of the slips if the word was typed to its end; [Decoder.INF]
         *  when it can only be the beginning of it. */
        val err: Float,
        /** In the bundled dictionary. Only these may replace a typed word on
         *  their own: a word only the user taught never auto-corrects. */
        val static: Boolean,
        /** Two words: the space between them was missed. */
        val split: Boolean = false
    )

    /** What one typed string turned out to be. */
    class Reading(
        /** It is a word as it stands. */
        val known: Boolean,
        /** What it may stand for, likeliest first. */
        val cands: List<Cand>,
        /** What should replace it when the word ends, if anything. */
        val target: Cand?,
        /** It looks like a slip: not something to learn. */
        val slip: Boolean
    )

    private val learned = HashMap<String, Entry>()
    private var lex: Lexicon? = null
    private var slips: Slips? = null
    private var decoder: Decoder? = null

    /** What followed one context, newest habits weighing most. */
    private class Follow {
        val next = HashMap<String, Float>()
        var total = 0f
        fun add(w: String) {
            // fading every other count a little each time lets a new habit
            // overtake an old one within a few uses
            if (next.size <= 400) { for (e in next.entries) e.setValue(e.value * FADE); total *= FADE }
            next[w] = (next[w] ?: 0f) + 1f
            total += 1f
        }
        companion object { private const val FADE = 0.96f }
    }

    /**
     * The user's own word sequences: context ("w" / "w2 w1" / "w3 w2 w1", or
     * [START] for the beginning of a message) → what came next.
     */
    private val follows = HashMap<String, Follow>()
    /** How often the user uses each word, whatever came before. */
    private val uses = HashMap<String, Float>()
    private var usesTotal = 0f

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
            val l = Lexicon.load(File(context.noBackupFilesDir, "lex"), langCode, LEXICON_VERSION) {
                context.assets.open("dict/$langCode.lex.xz")
            }
            val sl = Slips(Layouts.byCode(langCode))
            lex = l; slips = sl; decoder = Decoder(l, sl)
        } catch (_: Exception) {
        }
        // the learned file is read after the dictionary: migrating an old
        // file needs the typo test, which needs the dictionary
        try {
            val f = wordFile()
            if (f.exists()) readWordFile(f)
        } catch (_: Exception) {
        }
        if (forgetOld()) dirty = true
        try {
            val f = bigramFile()
            if (f.exists()) {
                var counted = false
                f.forEachLine { line ->
                    val p = line.split('\t')
                    if (p.size != 3) return@forEachLine
                    val c = p[2].toFloatOrNull() ?: 1f
                    if (p[0] == USES) { uses[p[1]] = c; usesTotal += c; counted = true; return@forEachLine }
                    val m = follows.getOrPut(p[0]) { Follow() }
                    m.next[p[1]] = c; m.total += c
                }
                // a file from before uses were counted on their own
                if (!counted) for ((k, m) in follows) if (' ' !in k) for ((w, c) in m.next) {
                    uses[w] = (uses[w] ?: 0f) + c; usesTotal += c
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
        if (oldRules && lex != null) Io.writer.execute { recheckLearned() }
    }

    /** The learned words predate the current typo test. */
    private var oldRules = false

    private fun readWordFile(f: File) {
        var v2 = false
        oldRules = true
        val t = now()
        f.forEachLine { line ->
            if (line.startsWith("#")) {
                if (line == HEADER || line == HEADER_V2) v2 = true
                if (line == HEADER) oldRules = false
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
                learned[w] = Entry(lvl, 0, t, 0)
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
     * May typing alone teach this word? Not when it reads as a slip, and not
     * a two-letter word: those are the shapes fast typing produces by the
     * hundred, and a typo once learned is a word the keyboard stops
     * correcting.
     */
    private fun autoLearnable(w: String): Boolean = learnable(w) && w.length >= 3 && !isSlip(w)

    /**
     * Remove what the rules above would not have let in: words that read as
     * slips and that the user never confirmed. Runs once, when the typo test
     * itself has changed, on the writer thread and one word at a time, so
     * typing never waits for it.
     */
    private fun recheckLearned() {
        val old = synchronized(this) {
            learned.filterValues { !it.blocked && !it.confirmed && it.level < EXPLICIT }.keys.toList()
        }
        val gone = HashSet<String>()
        for (w in old) synchronized(this) {
            val e = learned[w]
            if (e != null && !e.confirmed && e.level < EXPLICIT && (w.length < 3 || isSlip(w))) {
                learned.remove(w); gone.add(w)
            }
        }
        synchronized(this) {
            if (gone.isNotEmpty()) for (m in follows.values) {
                val it = m.next.entries.iterator()
                while (it.hasNext()) { val e = it.next(); if (e.key in gone) { m.total -= e.value; it.remove() } }
            }
            oldRules = false
            dirty = true
        }
        save()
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
        if (e == null && inLexicon(word)) return

        val typing = signal == Signal.TYPED || signal == Signal.USED
        // a typo-shaped word is never learned (or raised) by typing alone
        if (typing && (e == null || !e.confirmed) && (suspect || !autoLearnable(word))) return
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

    private fun inLexicon(w: String): Boolean {
        val l = lex ?: return false
        return l.contains(w) || w.lowercase().let { it != w && l.contains(it) }
    }

    /**
     * Does a dictionary word, mistyped, explain [word] better than "a word we
     * do not know"? Judged without the touches, so more leniently than a
     * correction: when in doubt it is not taught.
     */
    private fun isSlip(word: String): Boolean {
        if (inLexicon(word)) return false
        return read(word, null, emptyList(), 6).slip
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
            .filter { (w, e) -> !e.blocked && e.level < EXPLICIT && (e.suspect || isSlip(w)) }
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
        if (next.none { it.isLetter() } || next.any { it.isDigit() } || next.length > 32) return
        // never teach a sequence ending in a typo the user did not confirm
        if (!inLexicon(next) && learned[next]?.confirmed != true &&
            !isVisible(learned[next]) && !autoLearnable(next)) return
        val w = canonical(next)
        val ctx = context.takeLast(3).map { it.lowercase() }
        if (ctx.isEmpty()) follow(START).add(w)
        else for (n in 1..ctx.size) follow(ctx.takeLast(n).joinToString(" ")).add(w)
        uses[w] = (uses[w] ?: 0f) + 1f
        usesTotal += 1f
        if (usesTotal > MAX_USES) {
            val it = uses.entries.iterator()
            usesTotal = 0f
            while (it.hasNext()) {
                val e = it.next()
                e.setValue(e.value / 2)
                if (e.value < 0.3f) it.remove() else usesTotal += e.value
            }
        }
        dirty = true
    }

    private fun follow(key: String) = follows.getOrPut(key) { Follow() }

    /** A word as the dictionary writes it, so "The" at the start of a
     *  sentence and "the" inside it are one. */
    private fun canonical(w: String): String {
        val l = lex ?: return w
        val lc = w.lowercase()
        if (lc == w) return w
        val n = l.find(lc)
        return if (n > 0 && l.freq(n) > 0) l.word(n) else w
    }

    /** Session model: offer [word] again in this field right away. */
    fun sessionLearn(word: String) {
        if (ready) sessionLearnLocked(word)
    }

    /** True when [word] was committed in this field already. */
    fun inSession(word: String): Boolean = ready && synchronized(this) { session.containsKey(word) }

    @Synchronized
    private fun sessionLearnLocked(word: String) {
        if (learned[word]?.blocked == true || inLexicon(word) || !autoLearnable(word)) return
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
        follows.clear()
        uses.clear(); usesTotal = 0f
        session.clear()
        revoked.clear()
        Io.writer.execute { try { revokedFile().delete() } catch (_: Exception) {} }
        dirty = true
        save()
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
        if (isTrusted(learned[word]) || inLexicon(word)) return true
        val lc = word.lowercase()
        return lc != word && isTrusted(learned[lc])
    }

    // ------------------------------------------------------ language model
    /**
     * The words before the cursor, looked up once: how likely any word is to
     * come next, by the language's model and by the user's own habits.
     */
    private inner class Before(words: List<String>?) {
        private val ctx = words.orEmpty().takeLast(3).map { it.lowercase() }
        /** Model id of the last word (0 = start of a sentence), -1 unknown. */
        val id: Int
        /** The model's entry for the last two words together, or -1. */
        val pair: Int
        /** The user's sequences after one, two and three words. */
        val own: List<Follow?>

        init {
            val l = lex
            if (words == null || l == null) { id = -1; pair = -1; own = emptyList() }
            else {
                id = if (ctx.isEmpty()) 0 else l.idOf(l.find(ctx.last()))
                val a = if (ctx.size >= 2) l.idOf(l.find(ctx[ctx.size - 2])) else 0
                pair = if (id > 0 && a >= 0) l.pair(a, id) else -1
                own = if (ctx.isEmpty()) listOf(follows[START])
                else (1..ctx.size).map { follows[ctx.takeLast(it).joinToString(" ")] }
            }
        }

        /** P(word) by the language alone, after these words. */
        fun language(l: Lexicon, node: Int, plain: Float): Float {
            if (id < 0 || node <= 0) return plain
            val w = l.idOf(node)
            if (w < 0) return plain * 0.4f
            val e = l.pair(id, w)
            var p = if (e >= 0) kotlin.math.exp(l.pairLnP(e)) else plain * 0.4f
            if (pair >= 0) {
                val s = l.tripleStart(pair)
                val k = l.triples(pair)
                if (k > 0) {
                    var hit = 0f
                    for (t in s until s + k) if (l.tripleWord(t) == w) { hit = kotlin.math.exp(l.tripleLnP(t)); break }
                    p = if (hit > 0f) 0.75f * hit + 0.25f * p else 0.6f * p
                }
            }
            return p
        }

        /** P(word) here for this user. [trust] scales how fast the user's own
         *  sequences take over from the language's. */
        fun blended(l: Lexicon?, word: String, node: Int, trust: Float): Float {
            val plain = plainP(l, word, node)
            var p = if (l != null) language(l, node, plain) else plain
            if (usesTotal > 0f) {
                val k = minOf(0.35f, usesTotal / (usesTotal + 2500f))
                p = k * (uses[word] ?: 0f) / usesTotal + (1 - k) * p
            }
            for ((i, m) in own.withIndex()) {
                if (m == null || m.total <= 0f) continue
                val k = m.total / (m.total + SHY[i] / trust)
                p = k * (m.next[word] ?: 0f) / m.total + (1 - k) * p
            }
            return p
        }
    }

    /** P(word) by itself. A learned word counts as one of middling use, more
     *  so the better it is known. */
    private fun plainP(l: Lexicon?, word: String, node: Int): Float {
        val own = learned[word]?.takeIf { it.level > 0 }?.let { 4e-6f * minOf(it.level, 12) }
            ?: if (session.containsKey(word)) 4e-6f else 0f
        val lang = if (l != null && node > 0 && l.freq(node) > 0) kotlin.math.exp(l.lnP(l.freq(node))) else 0f
        return maxOf(own, lang, 1e-10f)
    }

    // ------------------------------------------------- reading a typed word
    /**
     * Reads a typed string: is it a word, what else could it be, and should
     * something replace it when the word ends.
     *
     * @param before the words before it, oldest first; null when unknown
     * @param near for each letter, the keys its touch may have been aimed at
     *   ([SpatialModel.alternativesFor]); empty when there were no touches
     */
    @Synchronized
    fun analyse(typed: String, before: List<String>?, near: List<List<Pair<Char, Float>>>, max: Int, useSeeds: Boolean): Reading {
        if (typed.isEmpty()) return Reading(false, emptyList(), null, false)
        ensureLoaded()
        val r = read(typed, before, near, max, useSeeds)
        return if (r.target != null && isRevoked(typed)) Reading(r.known, r.cands, null, r.slip) else r
    }

    private fun read(typed: String, before: List<String>?, near: List<List<Pair<Char, Float>>>, max: Int,
                     useSeeds: Boolean = true): Reading {
        val l = lex
        val dec = decoder
        val sl = slips
        if (l == null || dec == null || sl == null) return Reading(false, emptyList(), null, false)
        val q = dec.Query(typed, near)
        val here = Before(before)
        val out = LinkedHashMap<String, Cand>()
        val self = l.find(q.text)
        val selfFreq = if (self > 0) l.freq(self) else 0
        val taught = learned[typed] ?: learned[q.text]
        val known = selfFreq > 0 || isTrusted(taught)

        fun offer(word: String, node: Int, h: Decoder.Hit) {
            if (word.equals(typed, ignoreCase = true) && (word == typed || l.flag(node) == 0)) return
            if (learned[word]?.blocked == true) return
            val price = minOf(h.err, h.ahead)
            val s = kotlin.math.ln(here.blended(l, word, node, 0.6f)) - price
            val old = out[word]
            if (old == null || s > old.score) out[word] = Cand(word, s, h.err, node > 0 && l.freq(node) > 0)
        }
        fun offerNode(node: Int, h: Decoder.Hit) {
            if (node <= 0 || l.flag(node) == Lexicon.HIDDEN) return
            offer(l.word(node), node, h)
        }
        if (useSeeds) {
            for (h in q.search(POOL)) offerNode(h.node, h)
            // words that belong here but are too rare on their own to have
            // been found: what usually follows the words before
            if (here.id >= 0 && typed.length >= 2) {
                for (e in l.pairStart(here.id) until l.pairEnd(here.id)) {
                    val node = l.nodeOf(l.pairWord(e))
                    val w = l.word(node)
                    if (w !in out) q.against(w)?.let { offerNode(node, it) }
                }
            }
        }
        for (m in here.own) if (m != null) for ((w, _) in m.next) if (w !in out) {
            val node = l.find(w.lowercase())
            q.against(w)?.let { offer(w, if (node > 0 && l.freq(node) > 0) node else -1, it) }
        }
        val a = q.text[0]
        val starts = sl.forLetter(a).filter { it.second < 6f }.map { it.first } + (if (q.n > 1) listOf(q.text[1]) else emptyList())
        for ((w, e) in learned) {
            if (!isVisible(e) || w in out || w[0].lowercaseChar() !in starts && (w.length < 2 || w[1] != a)) continue
            q.against(w)?.let { offer(w, -1, it) }
        }
        for (w in session.keys) if (w !in out && w != typed) q.against(w)?.let { offer(w, -1, it) }
        if (!known && useSeeds) splits(l, sl, q.text, here)?.let {
            out[it.word] = it
            // "داقتصاد" is "د اقتصاد", not "اقتصاد" with a letter too many
            if (it.err == GENITIVE) out.remove(it.word.substring(2))
        }

        val cands = out.values.sortedByDescending { it.score }
        // ---- the string as typed is a reading too
        val asTyped = if (selfFreq > 0) {
            val bias = if (selfFreq == 1) GHOST_BIAS else RARE_BIAS
            kotlin.math.ln(here.blended(l, typed, self, 0.6f)) + bias
        } else if (known || isVisible(taught)) kotlin.math.ln(plainP(l, typed, -1)) + RARE_BIAS
        else -l.lnTotal + UNKNOWN + (UNSETTLED[langCode] ?: 0f)
        fun whole(c: Cand) = c.err < Decoder.INF && c.static
        // as a finished word: only the slips count, not what may still come
        val ended = cands.filter { it.err < Decoder.INF }.map { it to finished(it, here, l) }.sortedByDescending { it.second }
        val first = ended.firstOrNull { whole(it.first) }
        val second = ended.firstOrNull { it !== first }
        val gain = if (first == null) -99f else first.second - asTyped
        val need = SURE + when { q.n <= 2 -> 2.4f; q.n == 3 -> 0.9f; else -> 0f } + (if (first?.first?.split == true) 1.0f else 0f) +
            (if (known) 1.2f else 0f)
        val taughtHere = isVisible(taught) || inSession(typed) || (uses[typed] ?: 0f) >= 1.5f
        val open = !known || (selfFreq in 1..RARE && !isTrusted(taught))
        val target = first?.first?.takeIf {
            open && !taughtHere && gain >= need && (second == null || first.second - second.second >= CLEAR)
        }
        // "i" → "I", "i'm" → "I'm"
        val mine = selfFreq > 0 && a == 'i' && langCode == "en" && typed == q.text && (typed.length == 1 || typed[1] == '\'')
        if (mine) return Reading(true, cands.take(max), Cand(l.word(self), 0f, 0f, true), false)
        val slip = !known && gain > -0.4f
        return Reading(known, cands.take(max).map { Cand(recase(typed, it.word), it.score, it.err, it.static, it.split) },
            target?.let { Cand(recase(typed, it.word), it.score, it.err, it.static, it.split) }, slip)
    }

    /** The score of a candidate if the user has typed all of it. */
    private fun finished(c: Cand, here: Before, l: Lexicon): Float {
        if (c.split) return c.score
        val n = l.find(c.word.lowercase())
        return kotlin.math.ln(here.blended(l, c.word, if (n > 0 && l.freq(n) > 0) n else -1, 0.6f)) - c.err
    }

    /** "دکور" → "د کور": two words with the space missed, or with a letter of
     *  the row above hit instead of it. */
    private fun splits(l: Lexicon, sl: Slips, t: String, here: Before): Cand? {
        if (t.length < 4) return null
        var best: Cand? = null
        fun tryAt(a: String, b: String, price: Float) {
            val x = l.find(a); if (x <= 0 || l.freq(x) < COMMON) return
            val y = l.find(b); if (y <= 0 || l.freq(y) < COMMON) return
            if (l.flag(x) == Lexicon.HIDDEN || l.flag(y) == Lexicon.HIDDEN) return
            // one-letter words are few, and most cuts next to one are chance
            if (a.length == 1 && l.freq(x) < ONE_LETTER || b.length == 1 && l.freq(y) < ONE_LETTER) return
            val wa = l.word(x)
            val s = kotlin.math.ln(here.blended(l, wa, x, 0.6f)) - price +
                kotlin.math.ln(Before(listOf(wa)).language(l, y, plainP(l, b, y)))
            if (best == null || s > best!!.score) best = Cand(wa + " " + l.word(y), s, price, static = true, split = true)
        }
        for (i in 1 until t.length) {
            // "دپاکستان": many write the Pashto genitive on to its word
            val price = if (i == 1 && langCode == "ps" && t[0] == 'د') GENITIVE else NO_SPACE
            tryAt(t.substring(0, i), t.substring(i), price)
        }
        for (i in 2 until t.length - 2) if (t[i] in sl.aboveSpace) tryAt(t.substring(0, i), t.substring(i + 1), WRONG_SPACE)
        return best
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

    // ---------------------------------------------------------- next word
    /**
     * The words likeliest to come next after [context] (oldest first; empty
     * at the start of a message).
     */
    @Synchronized
    fun predict(context: List<String>, max: Int, useSeeds: Boolean): List<String> {
        ensureLoaded()
        val l = lex
        val here = Before(context)
        val pool = HashMap<String, Int>()
        for (m in here.own) m?.next?.keys?.forEach { w ->
            if (learned[w]?.blocked != true) {
                val n = l?.find(w.lowercase()) ?: -1
                pool[w] = if (l != null && n > 0 && l.freq(n) > 0) n else -1
            }
        }
        if (context.isEmpty()) {
            // a fresh message: only openings the user has used before — no
            // guess beats an empty strip, which shows the shortcuts instead
            val m = here.own.firstOrNull() ?: return emptyList()
            return m.next.entries.filter { it.value >= 1.6f && it.key in pool }.sortedByDescending { it.value }.take(max).map { it.key }
        }
        val prev = context.last()
        if (l != null && useSeeds) {
            fun add(id: Int) { val n = l.nodeOf(id); if (l.flag(n) != Lexicon.HIDDEN) l.word(n).let { if (learned[it]?.blocked != true) pool[it] = n } }
            if (here.pair >= 0) for (t in l.tripleStart(here.pair).let { it until it + l.triples(here.pair) }) add(l.tripleWord(t))
            if (here.id > 0) for (e in l.pairStart(here.id) until l.pairEnd(here.id)) add(l.pairWord(e))
            if (pool.size < max) {
                // nothing is known about this word: what this user says most,
                // then what everyone does
                uses.entries.sortedByDescending { it.value }.take(12).forEach { (w, _) ->
                    if (w.length > 2 && learned[w]?.blocked != true) pool.getOrPut(w) { l.find(w.lowercase()) }
                }
                for (id in 1..minOf(30, l.modelSize)) add(id)
            }
        }
        pool.keys.removeAll { it.equals(prev, ignoreCase = true) && (here.own.firstOrNull()?.next?.get(it) ?: 0f) < 1.5f }
        return pool.entries.map { (w, n) ->
            val p = here.blended(l, w, n, 1f)
            // how much likelier than anywhere else: words that follow
            // everything say little here
            val lift = minOf(MAX_LIFT, kotlin.math.ln(p / maxOf(plainP(l, w, n), 1e-7f)))
            w to kotlin.math.ln(p) + LIFT * lift
        }.sortedByDescending { it.second }.take(max).map { it.first }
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
            val sb = StringBuilder(if (oldRules) HEADER_V2 else HEADER).append('\n')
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
            for ((w, c) in uses.entries.sortedByDescending { it.value }.take(8000)) {
                sb.append(USES).append('\t').append(w).append('\t').append(round(c)).append('\n')
            }
            val all = ArrayList<Triple<String, String, Float>>()
            for ((k, m) in follows) for ((w, c) in m.next) if (c >= 0.25f) all.add(Triple(k, w, c))
            // over the limit the weakest go, one-word contexts last
            if (all.size > MAX_PAIRS) all.sortByDescending { (k, _, c) -> c + if (' ' in k) 0f else 1f }
            for (i in 0 until minOf(all.size, MAX_PAIRS)) {
                val (k, w, c) = all[i]
                sb.append(k).append('\t').append(w).append('\t').append(round(c)).append('\n')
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
