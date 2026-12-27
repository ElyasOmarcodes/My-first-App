package com.elyas.multiling

import android.content.Context
import androidx.preference.PreferenceManager
import java.io.File

/**
 * Clipboard history: the most recent copied texts, full length, plus the
 * ones the user pinned. How many are kept is the user's choice ([limit]);
 * pins are kept until unpinned and do not count towards it.
 *
 * On disk items are separated by a control character that never appears in
 * normal text, each preceded by the time it was copied.
 */
class ClipboardStore(private val context: Context) {

    class Clip(val text: String, val time: Long)

    companion object {
        private const val SEP = '\u0001'
        private const val TIME = '\u0002'
        private const val MAX_LEN = 100_000
        const val PREF_MAX = "clip_max"
        const val DEFAULT_MAX = 50
        const val MIN_MAX = 5
        const val MAX_MAX = 500
    }

    private var items: ArrayList<Clip>? = null
    private var pins: ArrayList<Clip>? = null

    private fun file(): File = File(context.filesDir, "clipboard.bin")
    private fun pinFile(): File = File(context.filesDir, "clipboard_pins.bin")

    /** How many copied texts to remember. */
    fun limit(): Int = PreferenceManager.getDefaultSharedPreferences(context)
        .getInt(PREF_MAX, DEFAULT_MAX).coerceIn(MIN_MAX, MAX_MAX)

    /** Read the history file up front (from a background thread) so the
     *  first copy doesn't block the keyboard. */
    fun preload() {
        ensureLoaded()
    }

    @Synchronized
    private fun ensureLoaded(): ArrayList<Clip> {
        items?.let { return it }
        fun read(f: File): ArrayList<Clip> {
            val list = ArrayList<Clip>()
            try {
                if (f.exists()) for (part in f.readText().split(SEP)) {
                    if (part.isEmpty()) continue
                    // files written before 1.4 carry no time
                    val cut = part.indexOf(TIME)
                    val t = if (cut in 1..15) part.substring(0, cut).toLongOrNull() else null
                    if (t != null) list.add(Clip(part.substring(cut + 1), t)) else list.add(Clip(part, 0))
                }
            } catch (_: Exception) {
            }
            return list
        }
        pins = read(pinFile())
        val list = read(file())
        items = list
        return list
    }

    private fun trim(list: ArrayList<Clip>) {
        val max = limit()
        while (list.size > max) list.removeAt(list.size - 1)
    }

    fun add(text: String) {
        if (text.isEmpty()) return
        val t = text.take(MAX_LEN)
        val list = ensureLoaded()
        if (pins?.any { it.text == t } == true) return // already kept as a pin
        // the keyboard re-reads the same clipboard each time it opens: that
        // is not a new copy and must not look like one
        if (list.firstOrNull()?.text == t) return
        list.removeAll { it.text == t }
        list.add(0, Clip(t, System.currentTimeMillis()))
        trim(list)
        save()
    }

    fun recent(): List<Clip> { val l = ensureLoaded(); trim(l); return ArrayList(l) }
    fun pinned(): List<Clip> { ensureLoaded(); return ArrayList(pins ?: emptyList()) }

    fun newest(): String? = ensureLoaded().firstOrNull()?.text

    /** Pin keeps an item for good (it survives the limit and clear-all). */
    fun togglePin(clip: Clip) {
        val recent = ensureLoaded()
        val p = pins ?: return
        if (p.removeAll { it.text == clip.text }) {
            recent.removeAll { it.text == clip.text }
            // back to its place in time
            val at = recent.indexOfFirst { it.time < clip.time }.let { if (it < 0) recent.size else it }
            recent.add(at, clip)
            trim(recent)
        } else {
            recent.removeAll { it.text == clip.text }
            p.add(0, clip)
        }
        save()
    }

    fun remove(clip: Clip) {
        val a = ensureLoaded().removeAll { it.text == clip.text }
        val b = pins?.removeAll { it.text == clip.text } == true
        if (a || b) save()
    }

    /** Clear the history — pinned items survive. */
    fun clear() {
        ensureLoaded().clear()
        save()
    }

    /** Put back what [recent] and [pinned] returned before a removal. */
    fun restore(recent: List<Clip>, pinned: List<Clip>) {
        ensureLoaded()
        items = ArrayList(recent)
        pins = ArrayList(pinned)
        save()
    }

    private fun save() {
        // snapshot on the caller's thread, write on the background thread —
        // clipboard items can total megabytes and froze the UI when written
        // inline
        val a = ArrayList(ensureLoaded())
        val b = ArrayList(pins ?: emptyList<Clip>())
        Io.writer.execute {
            fun write(f: File, l: List<Clip>) = try {
                f.writeText(l.joinToString(SEP.toString()) { "${it.time}$TIME${it.text}" })
            } catch (_: Exception) {
            }
            write(file(), a)
            write(pinFile(), b)
        }
    }
}
