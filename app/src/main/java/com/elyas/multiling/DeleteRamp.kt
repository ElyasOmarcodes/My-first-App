package com.elyas.multiling

import kotlin.math.max
import kotlin.math.pow

/**
 * How a held delete key speeds up. It starts as Android's own keyboard does
 * (400 ms, then a letter every 50 ms, faster after twenty); then whole words
 * go, each a little sooner than the one before, up to a fixed limit, so that
 * a paragraph takes seconds and the text can still be watched as it goes.
 */
object DeleteRamp {
    /** What is left of a pause once the deleting itself, begun at [since],
     *  has taken its time; otherwise a slow app would slow the key down.
     *  Never nothing: lifting the finger must get its turn. */
    fun rest(pause: Long, since: Long): Long =
        (pause - (android.os.SystemClock.uptimeMillis() - since)).coerceAtLeast(12L)

    const val START_MS = 400L
    private const val LETTERS = 20
    private const val WORD_FIRST_MS = 200.0
    private const val WORD_LAST_MS = 60.0
    private const val LONG_AFTER = 40

    /** Words the [i]th repeat removes; 0 means one letter. */
    fun words(i: Int): Int = when {
        i < LETTERS -> 0
        i < LETTERS + LONG_AFTER -> 1
        else -> 2
    }

    /** The pause after the [i]th repeat. */
    fun pause(i: Int): Long =
        if (i < LETTERS) 50L - i else max(WORD_LAST_MS, WORD_FIRST_MS * 0.9.pow(i - LETTERS)).toLong()

    /** Characters to remove for the last [n] words of [before]. A line break
     *  counts as a word, so lines are not joined unseen. */
    fun length(before: CharSequence, n: Int): Int {
        var i = before.length
        repeat(n) {
            val from = i
            while (i > 0 && before[i - 1] != '\n' && before[i - 1].isWhitespace()) i--
            if (i > 0 && before[i - 1] == '\n') { if (i == from) i-- }
            else while (i > 0 && !before[i - 1].isWhitespace()) i--
        }
        // never cut an emoji in half at the edge of what was read
        if (i == 0 && before.isNotEmpty() && Character.isLowSurrogate(before[0]) && before.length > 1) i = 1
        return before.length - i
    }
}
