package com.elyas.multiling

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import java.io.File

/** Read-only preferences over a map, so a theme can be drawn without being
 *  applied. */
class MapPrefs(private val m: Map<String, Any?>) : SharedPreferences {
    override fun getAll(): MutableMap<String, *> = HashMap(m)
    override fun contains(k: String?) = m[k] != null
    override fun getString(k: String?, d: String?) = m[k] as? String ?: d
    override fun getInt(k: String?, d: Int) = m[k] as? Int ?: d
    override fun getBoolean(k: String?, d: Boolean) = m[k] as? Boolean ?: d
    override fun getLong(k: String?, d: Long) = m[k] as? Long ?: d
    override fun getFloat(k: String?, d: Float) = m[k] as? Float ?: d
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(k: String?, d: MutableSet<String>?) = m[k] as? MutableSet<String> ?: d
    override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
}

/** The theme.txt format: one "key<TAB>type<TAB>value" per line. */
object ThemeText {

    fun parse(text: String): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for (line in text.lineSequence()) {
            val p = line.trimEnd('\r').split('\t')
            if (p.size != 3) continue
            val v: Any? = when (p[1]) {
                "b" -> p[2].toBooleanStrictOrNull()
                "i" -> p[2].toIntOrNull()
                "s" -> p[2]
                else -> null
            }
            if (v != null) out[p[0]] = v
        }
        return out
    }

    fun write(m: Map<String, Any?>): String = buildString {
        for ((k, v) in m) when (v) {
            is Boolean -> append(k).append("\tb\t").append(v).append('\n')
            is Int -> append(k).append("\ti\t").append(v).append('\n')
            is String -> append(k).append("\ts\t").append(v).append('\n')
        }
    }
}

/** Themes the user saved in the studio: one theme.txt each, named inside. */
object UserThemes {
    class Saved(val id: String, val name: String, val values: Map<String, Any>)

    /** Pref naming the saved theme in use; the "theme" pref keeps its base. */
    const val PREF = "theme_user"
    private const val NAME = "theme_name"

    private fun dir(c: Context) = File(c.filesDir, "themes")

    fun list(c: Context): List<Saved> = dir(c).listFiles { f -> f.name.endsWith(".txt") }.orEmpty()
        .sortedByDescending { it.name }
        .mapNotNull { f ->
            try {
                val m = ThemeText.parse(f.readText())
                Saved(f.name.removeSuffix(".txt"), m[NAME] as? String ?: "—", m - NAME)
            } catch (_: Exception) { null }
        }

    fun save(c: Context, name: String, values: Map<String, Any?>, id: String = System.currentTimeMillis().toString()): String {
        dir(c).mkdirs()
        val clean = name.replace('\t', ' ').replace('\n', ' ').trim()
        val f = File(dir(c), "$id.txt")
        val tmp = File(dir(c), "$id.tmp")
        tmp.writeText(ThemeText.write(linkedMapOf<String, Any?>(NAME to clean) + values))
        tmp.renameTo(f)
        return id
    }

    fun delete(c: Context, id: String) { File(dir(c), "$id.txt").delete() }

    /** The look as it stands now, ready to be saved or shared. */
    fun current(c: Context): Map<String, Any?> {
        val p = PreferenceManager.getDefaultSharedPreferences(c)
        val keep = ThemePresets.VISUAL_KEYS + ThemePresets.SAVED_TOO
        return p.all.filterKeys { it in keep }.toSortedMap()
    }

    /** Make [values] the look. Anything that is not about looks is ignored,
     *  whatever the file it came from says. */
    fun apply(c: Context, values: Map<String, Any>, id: String?): Int {
        val p = PreferenceManager.getDefaultSharedPreferences(c)
        val e = p.edit()
        for (k in ThemePresets.VISUAL_KEYS) e.remove(k)
        var n = 0
        for ((k, v) in values) {
            if (k !in ThemePresets.VISUAL_KEYS && k !in ThemePresets.SAVED_TOO) continue
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is String -> e.putString(k, v)
                else -> continue
            }
            n++
        }
        if (id != null) e.putString(PREF, id) else e.remove(PREF)
        e.apply()
        return n
    }
}
