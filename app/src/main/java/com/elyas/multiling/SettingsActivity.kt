package com.elyas.multiling

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceManager

/**
 * One settings area (typing, clipboard, feedback…) under a large collapsing
 * app bar. The index of areas is the Settings tab of [MainActivity]; how the
 * keyboard looks is the business of [DesignStudioActivity].
 */
class SettingsActivity : HkActivity() {

    companion object {
        /** Open one settings area, e.g. "typing", "clipboard". */
        fun intent(c: android.content.Context, screen: String): Intent =
            Intent(c, SettingsActivity::class.java).putExtra("open_screen", screen)

        /** Title for each screen, shown in the large collapsing app bar. */
        fun titleOf(screen: String): Int = when (screen) {
            "langs" -> R.string.pref_cat_langs
            "typing" -> R.string.pref_cat_typing
            "autotext" -> R.string.pref_cat_autotext
            "control" -> R.string.pref_cat_control
            "clipboard" -> R.string.clip_title
            "feedback" -> R.string.pref_cat_feedback
            "backup" -> R.string.pref_cat_dict
            else -> R.string.settings_title
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemePresets.bootstrap(this)

        // Without a screen (the system's "keyboard settings" gear, or the
        // keyboard's own settings key) the right destination is the
        // Settings tab of the main app, which lists every area.
        val screen = intent?.getStringExtra("open_screen")
        if (screen.isNullOrEmpty() || screen == "main") {
            startActivity(MainActivity.intent(this, MainActivity.TAB_SETTINGS))
            finish()
            return
        }
        // links from before the studio existed
        studioTool(screen)?.let {
            startActivity(DesignStudioActivity.intent(this, it))
            finish()
            return
        }

        Ui.edgeToEdge(this)
        setContentView(R.layout.activity_settings)
        findViewById<com.google.android.material.appbar.CollapsingToolbarLayout>(R.id.collapsing)
            .title = getString(titleOf(screen))
        findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
            .setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        Ui.padForBars(findViewById(R.id.settings_host), top = false, bottom = true)

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.settings_host, SettingsFragment.create(screen))
                .commit()
        }
    }

    private fun studioTool(screen: String): String? = when {
        screen == "look" -> DesignStudioActivity.THEMES
        screen == "sizes" -> DesignStudioActivity.SIZE
        screen == "colors" || screen.startsWith("col_") -> DesignStudioActivity.COLOURS
        else -> null
    }

    // ------------------------------------------------------------ fragment
    class SettingsFragment : PreferenceFragmentCompat() {

        private var pendingLang = "ps"

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            val screen = arguments?.getString("screen") ?: "main"
            val res = when (screen) {
                "langs" -> R.xml.prefs_langs
                "typing" -> R.xml.prefs_typing
                "autotext" -> R.xml.prefs_autotext
                "control" -> R.xml.prefs_control
                "clipboard" -> R.xml.prefs_clipboard
                "feedback" -> R.xml.prefs_feedback
                "backup" -> R.xml.prefs_backup
                else -> R.xml.prefs_typing
            }
            setPreferencesFromResource(res, rootKey)
            if (screen == "autotext") wireAutoText()
            if (screen == "backup") wireBackup()
            if (screen == "typing") wireTyping()
            if (screen == "clipboard") wireClipboard()
            findPreference<Preference>("hold_lesson")?.setOnPreferenceClickListener {
                startActivity(IntroActivity.lesson(requireContext()))
                true
            }
            findPreference<Preference>("screen_reader")?.setOnPreferenceClickListener {
                try { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) {}
                true
            }
            PrefIcons.apply(preferenceScreen)
        }

        /**
         * The rows of each section sit in one rounded card, like a native
         * settings screen, with the section heading above it. The cards are
         * drawn by [PrefGroupCards] behind the rows rather than being real
         * views, which keeps the stock preference list and its recycling.
         */
        override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            val c = requireContext()
            val list = listView ?: return
            val pad = Ui.dp(c, 16f)
            list.setPadding(pad, Ui.dp(c, 4f), pad, Ui.dp(c, 24f))
            list.clipToPadding = false
            list.isVerticalScrollBarEnabled = false
            list.overScrollMode = android.view.View.OVER_SCROLL_NEVER
            list.addItemDecoration(PrefGroupCards(c))
            // long-press any row: a tooltip with its name and what it does
            list.addOnChildAttachStateChangeListener(object :
                androidx.recyclerview.widget.RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(v: android.view.View) {
                    val t = v.findViewById<android.widget.TextView>(android.R.id.title)?.text
                    val s = v.findViewById<android.widget.TextView>(android.R.id.summary)
                        ?.takeIf { it.visibility == android.view.View.VISIBLE }?.text
                    if (v.isClickable || v.isLongClickable) Ui.tip(v, Ui.tipText(t, s))
                }
                override fun onChildViewDetachedFromWindow(v: android.view.View) {}
            })
            // rows arrive one after another the first time the screen shows
            if (savedInstanceState == null) {
                list.layoutAnimation =
                    android.view.animation.AnimationUtils.loadLayoutAnimation(c, R.anim.list_rise)
            }
            setDivider(null)
            setDividerHeight(0)
        }

        private fun wireAutoText() {
            findPreference<Preference>("autotext_manage")?.setOnPreferenceClickListener {
                startActivity(MainActivity.intent(requireContext(), MainActivity.TAB_SHORTCUTS))
                true
            }
            findPreference<Preference>("autotext_import")?.setOnPreferenceClickListener {
                openDocument(REQ_AUTOTEXT_IMPORT)
                true
            }
            findPreference<Preference>("autotext_export")?.setOnPreferenceClickListener {
                createDocument(REQ_AUTOTEXT_EXPORT, "autotext_${AutoTextStore.selectedLang(requireContext())}.txt")
                true
            }
        }

        /**
         * "Learned words": everything the keyboard picked up from typing, per
         * language, with a checkbox each. Removing blocks the word, so the
         * keyboard does not quietly learn it again.
         */
        private fun wireTyping() {
            findPreference<Preference>("learned_words")?.setOnPreferenceClickListener {
                showLearnedWords()
                true
            }
            findPreference<Preference>("mail_saved")?.setOnPreferenceClickListener {
                showSavedMails()
                true
            }
        }

        /** The remembered e-mail addresses: tick to delete, or add one. */
        private fun showSavedMails() {
            val ctx = requireContext()
            val all = EmailStore(ctx).all().toTypedArray()
            if (all.isEmpty()) { addMail(); return }
            val checked = BooleanArray(all.size)
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.pref_mail_saved)
                .setMultiChoiceItems(all, checked) { _, which, on -> checked[which] = on }
                .setPositiveButton(R.string.learned_delete) { _, _ ->
                    val st = EmailStore(ctx)
                    for (i in all.indices) if (checked[i]) st.remove(all[i])
                    AutoTextStore.bumpDataVersion(ctx)
                }
                .setNeutralButton(R.string.autotext_add) { _, _ -> addMail() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        private fun addMail() {
            val ctx = requireContext()
            val field = android.widget.EditText(ctx)
            field.inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            field.hint = "name@gmail.com"
            field.textDirection = android.view.View.TEXT_DIRECTION_LTR
            val box = android.widget.FrameLayout(ctx)
            val m = Ui.dp(ctx, 22f)
            box.addView(field, android.widget.FrameLayout.LayoutParams(-1, -2).apply { setMargins(m, m / 2, m, 0) })
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.mail_add)
                .setView(box)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val a = field.text.toString().trim()
                    if (EmailText.isAddress(a)) {
                        EmailStore(ctx).use(a, sure = true)
                        AutoTextStore.bumpDataVersion(ctx)
                        toast(getString(R.string.done))
                    } else toast(getString(R.string.mail_wrong))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        private fun wireClipboard() {
            findPreference<Preference>("clip_wipe")?.setOnPreferenceClickListener {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.pref_clip_wipe)
                    .setMessage(R.string.clip_wipe_q)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        ClipboardStore(requireContext()).clear()
                        toast(getString(R.string.done))
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                true
            }
        }

        private fun showLearnedWords() {
            val ctx = requireContext()
            val items = ArrayList<Pair<String, String>>()   // code, word
            for (l in Layouts.ALL) {
                for ((w, _) in WordStore(ctx, l.code).learnedWords()) items.add(l.code to w)
            }
            if (items.isEmpty()) {
                toast(getString(R.string.learned_none))
                return
            }
            val labels = items.map { (code, w) -> "$w   ·  ${code.uppercase()}" }.toTypedArray()
            val checked = BooleanArray(items.size)
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.pref_learned_words)
                .setMultiChoiceItems(labels, checked) { _, which, on -> checked[which] = on }
                .setPositiveButton(R.string.learned_delete) { _, _ ->
                    val byLang = HashMap<String, MutableList<String>>()
                    for (i in items.indices) if (checked[i]) {
                        byLang.getOrPut(items[i].first) { ArrayList() }.add(items[i].second)
                    }
                    var n = 0
                    for ((code, words) in byLang) {
                        val ws = WordStore(ctx, code)
                        for (w in words) { ws.forget(w); n++ }
                        ws.save()
                    }
                    if (n > 0) {
                        AutoTextStore.bumpDataVersion(ctx)
                        toast(getString(R.string.learned_deleted, Ui.digits(ctx, n)))
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        private fun wireBackup() {
            findPreference<Preference>("settings_export")?.setOnPreferenceClickListener {
                createDocument(REQ_SETTINGS_EXPORT, "keyboard_settings.txt")
                true
            }
            findPreference<Preference>("settings_import")?.setOnPreferenceClickListener {
                openDocument(REQ_SETTINGS_IMPORT)
                true
            }
            findPreference<Preference>("settings_reset")?.setOnPreferenceClickListener {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.pref_settings_reset)
                    .setMessage(R.string.settings_reset_q)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        resetToDefaults()
                        toast(getString(R.string.done))
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                true
            }
            findPreference<Preference>("dict_import")?.setOnPreferenceClickListener {
                chooseLanguage { openDocument(REQ_DICT_IMPORT) }
                true
            }
            findPreference<Preference>("dict_export")?.setOnPreferenceClickListener {
                chooseLanguage { createDocument(REQ_DICT_EXPORT, "dict_$pendingLang.txt") }
                true
            }
            findPreference<Preference>("clean_typos")?.setOnPreferenceClickListener {
                cleanLearnedTypos()
                true
            }
            findPreference<Preference>("clear_learned")?.setOnPreferenceClickListener {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.pref_clear_learned)
                    .setMessage(R.string.clear_learned_q)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        for (l in Layouts.ALL) {
                            WordStore(requireContext(), l.code).clearLearned()
                        }
                        AutoTextStore.bumpDataVersion(requireContext())
                        toast(getString(R.string.done))
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                true
            }
        }

        /**
         * Sweep the learned dictionary for words that are one slip away from
         * a real word. The old rule saved anything typed twice, so a month of
         * use leaves hundreds of habitual mistypings behind — and once saved,
         * a misspelling stops being correctable and starts being suggested.
         * Shows what would go before removing anything.
         */
        private fun cleanLearnedTypos() {
            val ctx = requireContext()
            val found = LinkedHashMap<String, MutableList<String>>()
            var total = 0
            for (l in Layouts.ALL) {
                val bad = WordStore(ctx, l.code).suspiciousLearned()
                if (bad.isNotEmpty()) {
                    found[l.code] = bad.toMutableList()
                    total += bad.size
                }
            }
            if (total == 0) {
                toast(getString(R.string.clean_typos_none))
                return
            }
            val preview = found.values.flatten().take(40).joinToString("، ")
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.pref_clean_typos)
                .setMessage(getString(R.string.clean_typos_q, total) + "\n\n" + preview)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    for ((code, words) in found) {
                        WordStore(ctx, code).forgetAll(words)
                    }
                    AutoTextStore.bumpDataVersion(ctx)
                    toast(getString(R.string.done))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        // -------------------------------------------- settings serialization
        private fun exportSettings(): String {
            val p = PreferenceManager.getDefaultSharedPreferences(requireContext())
            val sb = StringBuilder()
            for ((k, v) in p.all) {
                when (v) {
                    is Boolean -> sb.append(k).append("\tb\t").append(v).append('\n')
                    is Int -> sb.append(k).append("\ti\t").append(v).append('\n')
                    is String -> sb.append(k).append("\ts\t").append(v).append('\n')
                    is Set<*> -> sb.append(k).append("\tss\t")
                        .append(v.joinToString(",")).append('\n')
                }
            }
            return sb.toString()
        }

        private fun importSettings(text: String): Int {
            val p = PreferenceManager.getDefaultSharedPreferences(requireContext())
            val e = p.edit()
            var n = 0
            for (line in text.lineSequence()) {
                val parts = line.split('\t')
                if (parts.size != 3) continue
                val (k, t, v) = parts
                try {
                    when (t) {
                        "b" -> e.putBoolean(k, v.toBoolean())
                        "i" -> e.putInt(k, v.toInt())
                        "s" -> e.putString(k, v)
                        "ss" -> e.putStringSet(
                            k, v.split(',').filter { it.isNotEmpty() }.toSet()
                        )
                        else -> continue
                    }
                    n++
                } catch (_: Exception) {
                }
            }
            e.apply()
            return n
        }

        private fun resetToDefaults() {
            val p = PreferenceManager.getDefaultSharedPreferences(requireContext())
            // the look and the behaviour start afresh; the app's language and
            // what the user has been shown already are not settings to undo
            val lang = p.getString("app_lang", null)
            val told = listOf("app_lang_chosen", "intro_done", "hold_tour_seen").filter { p.getBoolean(it, false) }
            p.edit().clear().apply {
                if (lang != null) putString("app_lang", lang)
                for (k in told) putBoolean(k, true)
            }.apply()
            try {
                val text = requireContext().assets.open("default_settings.txt")
                    .bufferedReader().readText()
                importSettings(text)
            } catch (_: Exception) {
            }
        }

        /**
         * The stock multi-select dialog only saves on OK, so ticking a
         * language and closing the dialog any other way threw the change
         * away. Here every tick is saved the moment it is made.
         */
        override fun onDisplayPreferenceDialog(preference: Preference) {
            if (preference is androidx.preference.MultiSelectListPreference) {
                showMultiSelect(preference)
                return
            }
            super.onDisplayPreferenceDialog(preference)
        }

        private fun showMultiSelect(pref: androidx.preference.MultiSelectListPreference) {
            val values = pref.entryValues
            val chosen = HashSet(pref.values)
            val checked = BooleanArray(values.size) { chosen.contains(values[it].toString()) }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(pref.title)
                .setMultiChoiceItems(pref.entries, checked) { dlg, which, on ->
                    val v = values[which].toString()
                    if (on) chosen.add(v) else chosen.remove(v)
                    if (chosen.isEmpty()) {
                        // the keyboard needs at least one language
                        chosen.add(v)
                        (dlg as? androidx.appcompat.app.AlertDialog)?.listView?.setItemChecked(which, true)
                        return@setMultiChoiceItems
                    }
                    if (pref.callChangeListener(HashSet(chosen))) pref.values = HashSet(chosen)
                }
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }

        // ------------------------------------------------------ SAF helpers
        private fun chooseLanguage(then: () -> Unit) {
            val names = Layouts.ALL.map { it.nativeName }.toTypedArray()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.pref_languages)
                .setItems(names) { _, which ->
                    pendingLang = Layouts.ALL[which].code
                    then()
                }
                .show()
        }

        @Suppress("DEPRECATION")
        private fun openDocument(requestCode: Int) {
            try {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                intent.addCategory(Intent.CATEGORY_OPENABLE)
                intent.type = "text/*"
                startActivityForResult(intent, requestCode)
            } catch (e: Exception) {
                toast(e.message ?: "error")
            }
        }

        @Suppress("DEPRECATION")
        private fun createDocument(requestCode: Int, name: String) {
            try {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
                intent.addCategory(Intent.CATEGORY_OPENABLE)
                intent.type = "text/plain"
                intent.putExtra(Intent.EXTRA_TITLE, name)
                startActivityForResult(intent, requestCode)
            } catch (e: Exception) {
                toast(e.message ?: "error")
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
            if (resultCode != Activity.RESULT_OK) return
            val uri = data?.data ?: return
            val ctx = requireContext()
            try {
                when (requestCode) {
                    REQ_DICT_IMPORT -> {
                        val text = ctx.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText() ?: return
                        val n = WordStore(ctx, pendingLang).importText(text)
                        AutoTextStore.bumpDataVersion(ctx)
                        toast(getString(R.string.imported_n_words, n))
                    }
                    REQ_DICT_EXPORT -> {
                        ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(WordStore(ctx, pendingLang).exportText())
                        }
                        toast(getString(R.string.done))
                    }
                    REQ_AUTOTEXT_IMPORT -> {
                        val text = ctx.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText() ?: return
                        val n = AutoTextStore.selected(ctx).importText(text)
                        AutoTextStore.bumpDataVersion(ctx)
                        toast(getString(R.string.imported_n_words, n))
                    }
                    REQ_AUTOTEXT_EXPORT -> {
                        ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(AutoTextStore.selected(ctx).exportText())
                        }
                        toast(getString(R.string.done))
                    }
                    REQ_SETTINGS_EXPORT -> {
                        ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(exportSettings())
                        }
                        toast(getString(R.string.done))
                    }
                    REQ_SETTINGS_IMPORT -> {
                        val text = ctx.contentResolver.openInputStream(uri)
                            ?.bufferedReader()?.readText() ?: return
                        val n = importSettings(text)
                        toast(getString(R.string.imported_n_words, n))
                    }
                }
            } catch (e: Exception) {
                toast(e.message ?: "error")
            }
        }

        private fun toast(msg: String) {
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }

        companion object {
            private const val REQ_DICT_IMPORT = 11
            private const val REQ_DICT_EXPORT = 12
            private const val REQ_AUTOTEXT_IMPORT = 13
            private const val REQ_AUTOTEXT_EXPORT = 14
            private const val REQ_SETTINGS_EXPORT = 15
            private const val REQ_SETTINGS_IMPORT = 16

            fun create(screen: String): SettingsFragment {
                val f = SettingsFragment()
                val b = Bundle()
                b.putString("screen", screen)
                f.arguments = b
                return f
            }
        }
    }
}
