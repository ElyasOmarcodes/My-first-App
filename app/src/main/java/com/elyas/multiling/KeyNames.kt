package com.elyas.multiling

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** How keys are called when they are read aloud. */
object KeyNames {
    /**
     * Letters only Pashto has. Hardly any phone has a Pashto voice, and a
     * Persian, Urdu or Arabic one skips these letters; so their names are
     * spelt with letters all of those voices can say.
     */
    private val PASHTO = mapOf(
        "ټ" to "پشتو تې", "ډ" to "پشتو دال", "ړ" to "پشتو رې", "ږ" to "پشتو ژې", "ښ" to "پشتو شین",
        "ڼ" to "پشتو نون", "ځ" to "پشتو زې", "څ" to "پشتو سې", "ګ" to "گاف",
        "ی" to "نارینه یې", "ي" to "معروفه یې", "ې" to "مجهوله یې", "ۍ" to "مؤنثه یې", "ئ" to "فعلی یې"
    )

    private var signs: Map<String, String>? = null
    private var signsFor = ""

    private fun signs(c: Context): Map<String, String> {
        val l = AppLocale.current(c)
        signs?.let { if (signsFor == l) return it }
        signsFor = l
        return c.resources.getStringArray(R.array.a11y_signs)
            .associate { it.substring(0, it.indexOf('=', 1)) to it.substring(it.indexOf('=', 1) + 1) }
            .also { signs = it }
    }

    fun char(c: Context, label: String, lang: String): String =
        (if (lang == "ps") PASHTO[label] else null) ?: signs(c)[label] ?: label
}

/**
 * Reads the pressed key aloud with the phone's own voice, for people who see
 * a little and do not use a screen reader. With a screen reader on, that one
 * speaks and this stays silent.
 */
class KeySpeaker(c: Context) {
    private var ready = false
    private val tts = TextToSpeech(c.applicationContext) { ready = it == TextToSpeech.SUCCESS; if (ready) rate() }
    private val voices = HashMap<String, Locale>()
    private var current: Locale? = null

    private fun rate() { tts.setSpeechRate(1.25f) }

    private fun voice(lang: String): Locale = voices.getOrPut(lang) {
        val chain = when (lang) {
            "ps" -> listOf("ps", "fa", "ur", "ar")
            "fa" -> listOf("fa", "ar", "ur")
            "ur" -> listOf("ur", "fa", "ar")
            "ar" -> listOf("ar", "fa")
            else -> listOf(lang)
        }.map { Locale(it) }
        chain.firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE } ?: Locale.getDefault()
    }

    fun say(text: String, lang: String) {
        if (!ready || text.isBlank()) return
        try {
            val v = voice(lang)
            if (v != current) { tts.language = v; current = v }
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "key")
        } catch (_: Exception) {
        }
    }

    fun close() { try { tts.stop(); tts.shutdown() } catch (_: Exception) {} }
}
