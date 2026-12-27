package com.elyas.multiling

/**
 * Keyboard layouts for every supported language, modeled on classic
 * multilingual phone keyboards: the small hint character on each key is
 * typed with Shift, and long-press shows it plus extra alternates.
 */
object Layouts {

    private fun k(label: String, shifted: String? = null, alts: String = "", w: Float = 1f) =
        KeyDef(label, shifted, if (alts.isEmpty()) emptyList() else alts.split(" "), width = w)

    private fun shiftKey(w: Float = 1.4f) = KeyDef("⇧", code = Keys.SHIFT, width = w)
    private fun delKey(w: Float = 1.4f) = KeyDef("⌫", code = Keys.DELETE, width = w, repeatable = true)

    // ---------------------------------------------------------------- Pashto
    private val psRows = listOf(
        listOf(
            k("ض", "ً"), k("ص", "ٌ"), k("ث", "ٍ"), k("ق", "َ"), k("ف", "ُ"),
            k("غ", "ِ"), k("ع", "ّ"), k("ه", "ۀ", "ة ہ ْ"), k("خ", "ځ"),
            k("ح", "څ"), k("ج", "]", "}"), k("چ", "[", "{")
        ),
        listOf(
            k("ش", "ښ"), k("س", "ۍ"), k("ی", "ي", "ې ئ ى"), k("ب", "پ"),
            k("ل", "أ"), k("ا", "آ", "أ إ ء"), k("ت", "ټ"), k("ن", "ڼ", "ں"),
            k("م", "ة"), k("ک", "ك"), k("ګ", "گ")
        ),
        listOf(
            shiftKey(), k("ظ", "ئ"), k("ط", "ې"), k("ز", "ژ"), k("ر", "ء"),
            k("ذ", "؟"), k("د", "ډ"), k("ړ", "ؤ"), k("و", "،", "ؤ"), k("ږ", "ے"), delKey()
        )
    )

    // ------------------------------------------------------------ Dari/Farsi
    // standard Persian layout: only Dari/Farsi letters — no Pashto-specific
    // characters and no extra yā forms
    /**
     * Persian / Dari: the standard mobile layout (ISIRI 9147 as on Gboard
     * and AOSP — 11 / 11 / 10 keys, plus Shift for the diacritics); diacritics and the rarer
     * forms on long-press.
     */
    private val faRows = listOf(
        listOf(
            k("ض", "ً"), k("ص", "ٌ"), k("ث", "ٍ"), k("ق", "َ"), k("ف", "ُ"),
            k("غ", "ِ"), k("ع", "ّ"), k("ه", "ۀ", "ة هٔ"), k("خ", "ْ"),
            k("ح", "ٔ"), k("ج", "ٰ")
        ),
        listOf(
            k("ش"), k("س"), k("ی", "ي", "ى ئ"), k("ب"),
            k("ل"), k("ا", "آ", "أ إ ء"), k("ت", "ة"), k("ن", "«"),
            k("م", "»"), k("ک", "ك"), k("گ")
        ),
        listOf(
            shiftKey(1f), k("ظ"), k("ط"), k("ژ"), k("ز"), k("ر"),
            k("ذ"), k("د"), k("پ"), k("و", "ؤ"), k("چ"), delKey(1f)
        )
    )

    // ---------------------------------------------------------------- Arabic
    /**
     * Arabic: the standard mobile layout (Arabic 101 as on Gboard and AOSP —
     * 11 / 11 / 10 keys, plus Shift for the harakat); hamza forms and harakat on long-press.
     */
    private val arRows = listOf(
        listOf(
            k("ض", "ً"), k("ص", "ٌ"), k("ث", "ٍ"), k("ق", "َ"), k("ف", "ُ"),
            k("غ", "ِ"), k("ع", "ّ"), k("ه", "ْ"), k("خ", "ٔ"),
            k("ح", "ٰ"), k("ج")
        ),
        listOf(
            k("ش"), k("س"), k("ي", "ى", "ئ"), k("ب"),
            k("ل", "لا", "لأ لإ لآ"), k("ا", "أ", "إ آ ء"), k("ت"), k("ن"),
            k("م"), k("ك", "؛"), k("ط")
        ),
        listOf(
            shiftKey(1f), k("ذ"), k("ء", "ئ", "أ إ آ"), k("ؤ"), k("ر"), k("ى", "ئ"),
            k("ة"), k("و", "ؤ"), k("ز"), k("ظ"), k("د"), delKey(1f)
        )
    )

    // ------------------------------------------------------------------ Urdu
    /**
     * Urdu: the standard phonetic layout (CRULP, as on Gboard, AOSP and
     * HeliBoard) — each letter on the Latin key it sounds like, 10 / 9 / 7
     * keys; Shift gives the Urdu-only and Arabic letters (ٹ ڈ ڑ ں ھ ص ض ظ
     * غ خ ث ذ ژ آ ئ ۃ ۓ ؤ).
     */
    private val urRows = listOf(
        listOf(
            k("ق", "ْ"), k("و", "ؤ"), k("ع", "ٰ"), k("ر", "ڑ"), k("ت", "ٹ"),
            k("ے", "ۓ"), k("ء", "ئ"), k("ی", "ي", "ى ئ"), k("ہ", "ۃ", "ۂ ه ھ"),
            k("پ", "ُ")
        ),
        listOf(
            k("ا", "آ", "أ إ"), k("س", "ص"), k("د", "ڈ"), k("ف", "ِ"),
            k("گ", "غ"), k("ح", "ھ"), k("ج", "ض"), k("ک", "خ", "ك"), k("ل", "َ")
        ),
        listOf(
            shiftKey(1.5f), k("ز", "ذ"), k("ش", "ژ"), k("چ", "ث"), k("ط", "ظ"),
            k("ب", "ً"), k("ن", "ں", "ڻ"), k("م", "ّ"), delKey(1.5f)
        )
    )

    // --------------------------------------------------------------- English
    private val enRows = listOf(
        listOf(
            k("q", null, "1", ), k("w", null, "2"), k("e", null, "3 è é ê ë"),
            k("r", null, "4"), k("t", null, "5"), k("y", null, "6"),
            k("u", null, "7 ù ú û ü"), k("i", null, "8 ì í î ï"),
            k("o", null, "9 ò ó ô ö"), k("p", null, "0")
        ),
        listOf(
            k("a", null, "@ à á â ä"), k("s", null, "# ß"), k("d", null, "$"),
            k("f", null, "%"), k("g", null, "&"), k("h", null, "-"),
            k("j", null, "+"), k("k", null, "("), k("l", null, ")")
        ),
        listOf(
            shiftKey(), k("z", null, "*"), k("x", null, "\""), k("c", null, "' ç"),
            k("v", null, ":"), k("b", null, ";"), k("n", null, "! ñ"),
            k("m", null, "?"), delKey()
        )
    )

    /** Rich long-press set on the tatweel key: punctuation, diacritics and
     *  ZWNJ, with the comma and the Islamic phrase ligatures ﷲ ﷺ ﷻ ﷽ on
     *  the LAST row — the popup opens above the key, so the last items sit
     *  closest to the finger. (No digits here: the numpad covers those.) */
    private fun rtlExtraKey(@Suppress("UNUSED_PARAMETER") digits: String): KeyDef {
        val alts = listOf(
            "؛", "٪", "«", "»", "؟", "!",
            "ً", "ٌ", "ٍ", "َ", "ُ", "ِ",
            "ّ", "ْ", "ٔ", "ٰ", "zwnj", "…",
            "ـ", ".", "ﷲ", "ﷺ", "ﷻ", "﷽"
        )
        return KeyDef("،", null, alts)
    }

    /** Rich period-key long-press set (RTL). */
    private val rtlPeriodAlts = listOf(
        "،", "؟", "!", ":", "؛", "…", "\"", "'", "@", "&", "#",
        "(", ")", "-", "_", "+", "=", "/", "\\", "«", "»", "<", ">",
        "{", "}", "°", "❤"
    )

    val PASHTO = Language(
        "ps", "پښتو", psRows, "۰۱۲۳۴۵۶۷۸۹", rtl = true,
        periodAlts = rtlPeriodAlts, extraKey = rtlExtraKey("۰۱۲۳۴۵۶۷۸۹")
    )
    val DARI = Language(
        "fa", "دري", faRows, "۰۱۲۳۴۵۶۷۸۹", rtl = true,
        periodAlts = rtlPeriodAlts, extraKey = rtlExtraKey("۰۱۲۳۴۵۶۷۸۹")
    )
    val ARABIC = Language(
        "ar", "العربية", arRows, "٠١٢٣٤٥٦٧٨٩", rtl = true,
        periodAlts = rtlPeriodAlts, extraKey = rtlExtraKey("٠١٢٣٤٥٦٧٨٩")
    )
    val URDU = Language(
        "ur", "اردو", urRows, "۰۱۲۳۴۵۶۷۸۹", rtl = true,
        period = "۔", periodAlts = listOf(".") + rtlPeriodAlts,
        extraKey = rtlExtraKey("۰۱۲۳۴۵۶۷۸۹")
    )
    val ENGLISH = Language(
        "en", "English", enRows, "0123456789", rtl = false,
        period = ".",
        periodAlts = listOf(
            ",", "?", "!", ":", ";", "…", "\"", "'", "@", "&", "#",
            "(", ")", "-", "_", "+", "=", "/", "\\", "<", ">", "{", "}", "°", "❤"
        ),
        extraKey = KeyDef(
            ",", null, listOf(
                "date", "«", "—", "»", "time", "✗", "∴", "※", "∵", "✔",
                "@", "€", "§", "%", "*", "…", "$", "~", "★", "'", "\"", "-", "_"
            )
        )
    )

    val ALL = listOf(PASHTO, DARI, ARABIC, URDU, ENGLISH)

    fun byCode(code: String): Language = ALL.firstOrNull { it.code == code } ?: PASHTO

    // -------------------------------------------------------------- Symbols
    /** Symbols page 1. Digit row is localized per language, ordered 1…9,0. */
    /** Unicode forms of every digit for the long-press popup: Arabic-Indic,
     *  extended Arabic (Pashto/Farsi), superscript, subscript, circled,
     *  negative-circled, parenthesized, Roman, fullwidth and keycap. */
    private val DIGIT_VARIANTS: List<List<String>> = listOf(
        listOf("٠", "۰", "⁰", "₀", "⓪", "⓿", "０", "0️⃣"),
        listOf("١", "۱", "¹", "₁", "①", "❶", "⑴", "Ⅰ", "１", "1️⃣"),
        listOf("٢", "۲", "²", "₂", "②", "❷", "⑵", "Ⅱ", "２", "2️⃣"),
        listOf("٣", "۳", "³", "₃", "③", "❸", "⑶", "Ⅲ", "３", "3️⃣"),
        listOf("٤", "۴", "⁴", "₄", "④", "❹", "⑷", "Ⅳ", "４", "4️⃣"),
        listOf("٥", "۵", "⁵", "₅", "⑤", "❺", "⑸", "Ⅴ", "５", "5️⃣"),
        listOf("٦", "۶", "⁶", "₆", "⑥", "❻", "⑹", "Ⅵ", "６", "6️⃣"),
        listOf("٧", "۷", "⁷", "₇", "⑦", "❼", "⑺", "Ⅶ", "７", "7️⃣"),
        listOf("٨", "۸", "⁸", "₈", "⑧", "❽", "⑻", "Ⅷ", "８", "8️⃣"),
        listOf("٩", "۹", "⁹", "₉", "⑨", "❾", "⑼", "Ⅸ", "９", "9️⃣")
    )

    fun symbols1(lang: Language): List<List<KeyDef>> {
        val order = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 0)
        val digitRow = order.map { i ->
            val c = lang.digits[i].toString()
            val latin = ('0' + i).toString()
            val variants = DIGIT_VARIANTS[i].filter { it != c && it != latin }
            if (c == latin) KeyDef(latin, null, variants)
            else KeyDef(c, latin, listOf(latin) + variants)
        }
        return listOf(
            digitRow,
            listOf(
                k("@", null, "﹫"), k("#", null, "№ ♯"),
                k("$", "؋", "€ £ ¥ ¢ ₹ ₨ ₽ ₺ ₩ ¤ ₿"),
                k("%", "_", "‰ ٪ ‱"), k("&", null, "§ ¶"),
                k("-", null, "_ – — ±"), k("+", null, "±"),
                k("(", null, "[ { ⟨ ‹"), k(")", null, "] } ⟩ ›"),
                k("/", null, "\\ | ÷")
            ),
            listOf(
                KeyDef("=\\<", code = Keys.SYM2, width = 1.4f),
                k("*", null, "† ‡ ★ ✱"), k("\"", null, "“ ” „ « »"),
                k("'", null, "‘ ’ ` ′"), k(":", null, "∶"),
                if (lang.rtl) KeyDef("؛", ";") else k(";", "؛"),
                k("!", null, "¡ ‼"),
                if (lang.rtl) KeyDef("؟", "?", listOf("¿", "⁇"))
                else KeyDef("?", "؟", listOf("¿", "⁇")), delKey()
            )
        )
    }

    /** Symbols page 2. The "123" key shows the active language's digits. */
    fun symbols2(lang: Language): List<List<KeyDef>> {
        val digitsLabel = if (lang.digits[0] == '0') "123" else "۱۲۳"
        return listOf(
            listOf(
                k("~", null, "≈ ≃"), k("`", null, "´ ˝"), k("|", null, "¦"),
                k("•", null, "· ◦ ▪ ●"), k("√", null, "∛ ∜"),
                k("π", null, "µ Ω ∞ ∑ ∫ φ"), k("÷", null, "∕"), k("×", null, "∙ ⋅"),
                k("¶", null, "§"), k("∆", null, "∇ ∂")
            ),
            listOf(
                k("£"), k("€"), k("¥", null, "₹ ₨ ₽ ₺ ₩ ¢ ¤ ₿ ؋"),
                k("^", null, "ˆ ↑"), k("°", null, "± ‰ ℃ ℉"),
                k("=", null, "≠ ≡ ≤ ≥"), k("{"), k("}"), k("\\", null, "‖"),
                k("%", null, "‰ ٪ ‱")
            ),
            listOf(
                KeyDef(digitsLabel, code = Keys.SYM, width = 1.4f),
                k("©"), k("®"), k("™", null, "℠"), k("✓", null, "✔ ✗ ✘ ☑ ☐"),
                k("[", null, "⟦"), k("]", null, "⟧"),
                // real angle brackets on the face, guillemets on long-press
                k("<", null, "« ‹ ≪ ≤"), k(">", null, "» › ≫ ≥"), delKey()
            )
        )
    }

    /**
     * The control page: Esc Paste ▲ Copy Del / Tab ◀ All ▶ Cut /
     * Select Home ▼ End ⌫. People find these keys without looking, so their
     * places never change; only how they are drawn does. In a language
     * written from the right, a line begins at the right ([rtl]).
     */
    fun editPanel(c: android.content.Context, rtl: Boolean = false): List<List<KeyDef>> {
        fun act(code: Int, icon: Int, label: Int, repeat: Boolean = false, role: Int = 0) =
            KeyDef(c.getString(label), code = code, icon = icon, repeatable = repeat, role = role)
        fun arrow(code: Int) = KeyDef("", code = code, repeatable = true, role = Keys.ROLE_LETTER)
        return listOf(
            listOf(
                KeyDef("Esc", code = Keys.ESC),
                act(Keys.PASTE, R.drawable.ic_key_paste, R.string.ctl_paste),
                arrow(Keys.ARROW_UP),
                act(Keys.COPY, R.drawable.ic_key_copy, R.string.ctl_copy),
                act(Keys.FWD_DEL, R.drawable.ic_key_fwd_delete, R.string.ctl_fwd, true)
            ),
            listOf(
                KeyDef("Tab", code = Keys.TAB, icon = R.drawable.ic_key_tab),
                arrow(Keys.ARROW_LEFT),
                act(Keys.SELECT_ALL, R.drawable.ic_key_select_all, R.string.ctl_all, role = Keys.ROLE_LETTER),
                arrow(Keys.ARROW_RIGHT),
                act(Keys.CUT, R.drawable.ic_key_cut, R.string.ctl_cut)
            ),
            listOf(
                act(Keys.SHIFT, R.drawable.ic_key_select, R.string.ctl_select),
                act(Keys.HOME, KeyHelp.homeIcon(rtl), R.string.ctl_home),
                arrow(Keys.ARROW_DOWN),
                act(Keys.END, KeyHelp.endIcon(rtl), R.string.ctl_end),
                KeyDef("⌫", code = Keys.DELETE, repeatable = true)
            )
        )
    }

    /**
     * Number pad — always standard Latin digits; a long press gives the
     * language's own. The digits are letter keys, the signs around them
     * function keys, so the pad reads at a glance in every theme.
     */
    fun numPad(lang: Language, back: KeyDef, enterLabel: String = "↵"): List<List<KeyDef>> {
        fun d(n: Int): KeyDef {
            val own = lang.digits[n].toString()
            return if (own == n.toString()) k("$n") else k("$n", null, own)
        }
        fun op(s: String, vararg alt: String) =
            KeyDef(s, null, alt.toList(), width = 0.82f, role = Keys.ROLE_FUNCTION)
        return listOf(
            listOf(op("+", "±"), d(1), d(2), d(3), op("%", "‰", "٪")),
            listOf(op("-", "_", "–"), d(4), d(5), d(6), op("=", "≠", "≈")),
            listOf(op("×", "*"), d(7), d(8), d(9),
                KeyDef("⌫", code = Keys.DELETE, repeatable = true, width = 0.82f)),
            listOf(op("÷", "/"), KeyDef("*", null, listOf("("), role = Keys.ROLE_LETTER), d(0),
                KeyDef("#", null, listOf(")"), role = Keys.ROLE_LETTER), op(".", "٫", "…")),
            listOf(
                back.copy(width = 1.1f),
                KeyDef(",", null, listOf("،", "٬"), width = 0.8f),
                KeyDef("␣", code = Keys.SPACE, width = 1.6f),
                KeyDef(":", null, listOf("/", ";"), width = 0.8f),
                KeyDef(enterLabel, null, listOf("\u21e7\u21b5"), code = Keys.ENTER, width = 1.1f, hint = "\u21e7\u21b5")
            )
        )
    }

    /**
     * Characters a typo could plausibly stand for: the key's own shift/
     * alternate characters (missed long-press) plus physically adjacent
     * keys (fat-finger). Built from the layout itself.
     */
    fun confusionMap(lang: Language): Map<Char, Set<Char>> {
        val map = HashMap<Char, HashSet<Char>>()
        fun add(a: Char, b: Char) {
            if (a == b) return
            map.getOrPut(a) { HashSet() }.add(b)
            map.getOrPut(b) { HashSet() }.add(a)
        }
        val rows = lang.rows
        for ((ri, row) in rows.withIndex()) {
            val letters = row.filter { it.code == 0 && it.label.length == 1 }
            for ((li, key) in letters.withIndex()) {
                val c = key.label[0]
                key.shifted?.let { if (it.length == 1) add(c, it[0]) }
                for (alt in key.alternates) if (alt.length == 1) add(c, alt[0])
                letters.getOrNull(li - 1)?.let { add(c, it.label[0]) }
                letters.getOrNull(li + 1)?.let { add(c, it.label[0]) }
                for (nri in intArrayOf(ri - 1, ri + 1)) {
                    val nrow = rows.getOrNull(nri) ?: continue
                    val nletters = nrow.filter { it.code == 0 && it.label.length == 1 }
                    if (nletters.size < 2 || letters.size < 2) continue
                    val j = (li.toFloat() * (nletters.size - 1) / (letters.size - 1) + 0.5f).toInt()
                    nletters.getOrNull(j)?.let { add(c, it.label[0]) }
                }
            }
        }
        return map
    }

    /**
     * Items of the long-press-123 slide-to-select menu popup.
     * Text labels only — no emoji glyphs in the chrome.
     */
    /** Control sits bottom-left (nearest the finger that long-pressed 123),
     *  so it is pre-highlighted and a plain release opens it. */
    fun menuItems(c: android.content.Context): List<Pair<String, Int>> = listOf(
        c.getString(R.string.menu_langs) to Keys.LANGS,
        c.getString(R.string.menu_numbers) to Keys.NUMPAD,
        c.getString(R.string.menu_emoji) to Keys.EMOJI,
        c.getString(R.string.menu_kaomoji) to Keys.KAOMOJI,
        c.getString(R.string.menu_clipboard) to Keys.CLIPBOARD,
        c.getString(R.string.menu_voice) to Keys.MIC,
        c.getString(R.string.menu_control) to Keys.EDIT_PANEL,
        c.getString(R.string.menu_settings) to Keys.SETTINGS
    )
}
