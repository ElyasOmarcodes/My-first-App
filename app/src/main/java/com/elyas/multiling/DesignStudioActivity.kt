package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.preference.PreferenceManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider

/**
 * The design studio: everything about how the keyboard looks, in one place,
 * laid out like a design app. The keyboard itself stands on a stage at the
 * top and changes as you work; five tools along the bottom — themes,
 * colours, shape, size, text — open their options between the two. Touching
 * a part of the keyboard opens the tool for that part, and every step can be
 * undone.
 */
class DesignStudioActivity : HkActivity() {

    /** Survives rotation and the restyle after a new app colour. */
    class State : ViewModel() {
        val undo = ArrayList<Map<String, Any?>>()
        val redo = ArrayList<Map<String, Any?>>()
        var tool = THEMES
        var part = "col_key"
        /** Editing the second colour of a gradient. */
        var second = false
        /** Day or night on the stage; null follows the app. */
        var night: Boolean? = null
    }

    private class Part(val key: String, val label: Int, val gradient: Boolean = false, val alpha: Boolean = false, val color: (KbLook) -> Int)

    private val parts = listOf(
        Part("col_key", R.string.part_letters, gradient = true) { it.key.c1 },
        Part("col_special", R.string.part_function, gradient = true) { it.fn.c1 },
        Part("col_enter", R.string.part_enter) { it.action.c1 },
        Part("col_bg", R.string.part_background) { it.bg },
        Part("col_text", R.string.part_text) { it.text },
        Part("col_fn_text", R.string.part_fn_text) { it.fnText },
        Part("col_hint", R.string.part_hint) { it.hint },
        Part("col_accent", R.string.part_accent) { it.accent },
        Part("col_stroke", R.string.part_stroke, alpha = true) { it.stroke }
    )

    private lateinit var st: State
    private lateinit var p: SharedPreferences
    private lateinit var stage: KeyboardStage
    private lateinit var panel: LinearLayout
    private lateinit var scroll: NestedScrollView
    private lateinit var rail: FloatingTabBar
    private lateinit var btnUndo: ImageView
    private lateinit var btnRedo: ImageView
    private lateinit var btnNight: ImageView
    private lateinit var subtitle: TextView

    /** Values being dragged, shown on the stage but not saved yet. */
    private val live = HashMap<String, Any>()
    private var chips: List<Pair<Part, TextView>> = emptyList()

    private val importer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) importFrom(u) }
    private val exporter = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { u -> if (u != null) exportTo(u) }

    private fun dp(v: Float) = Ui.dp(this, v)
    private fun mat(a: Int) = Ui.attr(this, a)

    // ============================================================== screen
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemePresets.bootstrap(this)
        p = PreferenceManager.getDefaultSharedPreferences(this)
        st = ViewModelProvider(this)[State::class.java]
        if (savedInstanceState == null) {
            intent?.getStringExtra(TOOL)?.let { if (it in listOf(THEMES, COLOURS, SHAPE, SIZE, TEXT)) st.tool = it }
        }
        Ui.edgeToEdge(this)
        val wide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        stage = KeyboardStage(this, ::jumpTo)
        stage.maxHeight = if (wide) dp(250f) else (resources.displayMetrics.heightPixels * 0.29f).toInt()
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        top.addView(topBar(), LinearLayout.LayoutParams(-1, dp(60f)))
        val holder = FrameLayout(this)
        holder.addView(stage, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        top.addView(holder, LinearLayout.LayoutParams(-1, if (wide) 0 else -2, if (wide) 1f else 0f).apply { setMargins(dp(16f), dp(4f), dp(16f), dp(16f)) })
        top.setBackgroundColor(mat(com.google.android.material.R.attr.colorSurfaceContainer))
        ViewCompat.setElevation(top, dp(2f).toFloat())

        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16f), dp(14f), dp(16f), dp(24f)) }
        scroll = NestedScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(panel) }
        rail = FloatingTabBar(this)
        rail.setTabs(listOf(
            FloatingTabBar.Tab(THEMES, R.drawable.ic_m_grid, R.drawable.ic_m_grid, R.string.tool_themes),
            FloatingTabBar.Tab(COLOURS, R.drawable.ic_m_palette, R.drawable.ic_m_palette, R.string.tool_colours),
            FloatingTabBar.Tab(SHAPE, R.drawable.ic_m_corner, R.drawable.ic_m_corner, R.string.tool_shape),
            FloatingTabBar.Tab(SIZE, R.drawable.ic_m_height, R.drawable.ic_m_height, R.string.tool_size),
            FloatingTabBar.Tab(TEXT, R.drawable.ic_m_text_fields, R.drawable.ic_m_text_fields, R.string.tool_text)))
        val railBox = FrameLayout(this)
        railBox.setBackgroundColor(mat(R.attr.hkNavBar))
        railBox.addView(rail, FrameLayout.LayoutParams(-1, -2))

        val root = LinearLayout(this)
        root.setBackgroundColor(mat(android.R.attr.colorBackground))
        if (wide) {
            val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            side.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            side.addView(railBox, LinearLayout.LayoutParams(-1, -2))
            root.addView(top, LinearLayout.LayoutParams(0, -1, 1f))
            root.addView(side, LinearLayout.LayoutParams(0, -1, 1.1f))
            Ui.padForBars(side, top = true, bottom = false)
        } else {
            root.orientation = LinearLayout.VERTICAL
            root.addView(top, LinearLayout.LayoutParams(-1, -2))
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(railBox, LinearLayout.LayoutParams(-1, -2))
        }
        Ui.padForBars(top, top = true, bottom = wide)
        Ui.padForBars(railBox, top = false, bottom = true)
        setContentView(root)

        rail.onSelect = { id -> st.tool = id; showTool(true); refresh() }
        rail.onReselect = { scroll.smoothScrollTo(0, 0) }
        rail.select(st.tool, animate = false)
        showTool(false)
        refresh()
    }

    private fun iconButton(icon: Int, label: Int, click: (View) -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(mat(com.google.android.material.R.attr.colorOnSurface))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val q = dp(10f); setPadding(q, q, q, q)
        background = KbChrome.ripple(null, mat(com.google.android.material.R.attr.colorOnSurface), dp(22f).toFloat())
        contentDescription = getString(label)
        Ui.tip(this, getString(label))
        setOnClickListener(click)
    }

    private fun topBar(): View {
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8f), 0, dp(8f), 0) }
        val s = LinearLayout.LayoutParams(dp(44f), dp(44f))
        bar.addView(iconButton(R.drawable.ic_m_back, R.string.clip_back) { onBackPressedDispatcher.onBackPressed() }, s)
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        names.addView(TextView(this).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Hk_CardTitle)
            setText(R.string.studio_title); maxLines = 1; textSize = 18f; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        })
        subtitle = TextView(this).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Hk_Caption)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        names.addView(subtitle)
        bar.addView(names, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6f) })
        btnNight = iconButton(R.drawable.ic_m_dark, R.string.studio_night) {
            st.night = !(st.night ?: Ui.isNight(this)); refresh()
        }
        btnUndo = iconButton(R.drawable.ic_key_undo, R.string.studio_undo) { step(st.undo, st.redo) }
        btnRedo = iconButton(R.drawable.ic_key_redo, R.string.studio_redo) { step(st.redo, st.undo) }
        for (b in listOf(btnNight, btnUndo, btnRedo)) bar.addView(b, LinearLayout.LayoutParams(dp(42f), dp(44f)))
        bar.addView(iconButton(R.drawable.ic_m_more, R.string.studio_more, ::menu), LinearLayout.LayoutParams(dp(40f), dp(44f)))
        return bar
    }

    private fun menu(at: View) {
        val m = android.widget.PopupMenu(this, at)
        listOf(R.string.studio_save, R.string.studio_import, R.string.studio_export, R.string.studio_reset)
            .forEachIndexed { i, t -> m.menu.add(0, i, i, t) }
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                0 -> saveDialog(null)
                1 -> try { importer.launch(arrayOf("text/*", "application/octet-stream")) } catch (e: Exception) { toast(e.message ?: "error") }
                2 -> try { exporter.launch("theme.txt") } catch (e: Exception) { toast(e.message ?: "error") }
                3 -> change { ThemePresets.choose(this, themeId()) }
            }
            true
        }
        m.show()
    }

    private fun toast(s: CharSequence) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ============================================================= history
    private val tracked = ThemePresets.VISUAL_KEYS + ThemePresets.SAVED_TOO +
        setOf(UserThemes.PREF, "split_landscape", "nav_gap_auto", AppColor.PREF, AppColor.PREF_CUSTOM)

    private fun snapshot(): Map<String, Any?> = p.all.filterKeys { it in tracked }

    /** Run one step of design work, so that one undo takes it back. */
    private fun change(rebuild: Boolean = true, work: () -> Unit) {
        val before = snapshot()
        live.clear()
        work()
        if (snapshot() != before) {
            st.undo.add(before)
            if (st.undo.size > 60) st.undo.removeAt(0)
            st.redo.clear()
        }
        after(rebuild)
    }

    private fun edit(rebuild: Boolean = true, e: SharedPreferences.Editor.() -> Unit) = change(rebuild) { p.edit().apply(e).apply() }

    private fun step(from: ArrayList<Map<String, Any?>>, to: ArrayList<Map<String, Any?>>) {
        if (from.isEmpty()) return
        to.add(snapshot())
        val s = from.removeAt(from.size - 1)
        val e = p.edit()
        for (k in tracked) if (s[k] == null) e.remove(k)
        for ((k, v) in s) when (v) {
            is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is String -> e.putString(k, v)
        }
        e.apply()
        live.clear()
        stage.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        after(true)
    }

    private fun after(rebuild: Boolean) {
        if (AppColor.signature(this) != paintedWith) { recreate(); return }
        if (rebuild) showTool(false)
        refresh()
    }

    private val paintedWith by lazy { AppColor.signature(this) }

    // =============================================================== stage
    private fun prefsNow(): SharedPreferences = if (live.isEmpty()) p else MapPrefs(p.all + live)
    private fun night() = st.night ?: AppLook.wantsNight(this)
    private fun look(): KbLook = prefsNow().let { KbLook.from(it, night(), AppColor.seed(it)) }

    private fun themeId() = p.getString("theme", ThemePresets.DEFAULT) ?: ThemePresets.DEFAULT

    private fun themeName(): String {
        val u = p.getString(UserThemes.PREF, null)
        if (u != null) UserThemes.list(this).firstOrNull { it.id == u }?.let { return it.name }
        val i = resources.getStringArray(R.array.theme_values).indexOf(themeId())
        return resources.getStringArray(R.array.theme_names).getOrNull(i)?.removeSuffix("✦")?.trim() ?: ""
    }

    private fun refresh() {
        paintedWith
        val lk = look()
        stage.show(prefsNow(), lk)
        subtitle.text = themeName()
        btnUndo.isEnabled = st.undo.isNotEmpty(); btnUndo.alpha = if (st.undo.isEmpty()) 0.32f else 1f
        btnRedo.isEnabled = st.redo.isNotEmpty(); btnRedo.alpha = if (st.redo.isEmpty()) 0.32f else 1f
        btnNight.visibility = if (themeId() == KbLook.DYNAMIC) View.VISIBLE else View.GONE
        btnNight.setImageResource(if (night()) R.drawable.ic_m_light else R.drawable.ic_m_dark)
        for ((part, v) in chips) dot(v, part.color(lk))
    }

    /** A part of the keyboard was touched: open its tool. */
    private fun jumpTo(part: String) {
        if (part == "strip") open(TEXT)
        else {
            st.part = part; st.second = false
            open(COLOURS)
        }
    }

    private fun open(tool: String) {
        val other = tool != st.tool
        st.tool = tool
        rail.select(tool, animate = true)
        showTool(other)
        refresh()
    }

    // =============================================================== tools
    private fun showTool(animate: Boolean) {
        val y = scroll.scrollY
        val same = (panel.tag as? String)?.startsWith(st.tool) == true
        chips = emptyList()
        panel.removeAllViews()
        panel.tag = st.tool + st.part
        when (st.tool) {
            COLOURS -> colours()
            SHAPE -> shape()
            SIZE -> size()
            TEXT -> text()
            else -> themes()
        }
        if (same) scroll.post { scroll.scrollTo(0, y) } else scroll.scrollTo(0, 0)
        if (animate) {
            panel.alpha = 0f; panel.translationY = dp(16f).toFloat()
            panel.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
        }
    }

    // ---- building blocks
    private fun heading(text: Int, sub: Int = 0, first: Boolean = false) {
        panel.addView(TextView(this).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Hk_Section)
            setText(text); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(6f), dp(if (first) 2f else 20f), dp(6f), dp(if (sub == 0) 8f else 2f)) })
        if (sub != 0) panel.addView(TextView(this).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Hk_Caption)
            setText(sub); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(6f), 0, dp(6f), dp(8f)) })
    }

    private fun card(pad: Boolean = true): LinearLayout {
        val v = LayoutInflater.from(this).inflate(R.layout.item_group_card, panel, false)
        panel.addView(v)
        val rows = v.findViewById<LinearLayout>(R.id.group_rows)
        if (pad) rows.setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
        return rows
    }

    private fun slider(to: LinearLayout, key: String, title: Int, icon: Int, tone: Ui.Tone, min: Int, max: Int, def: Int,
                       show: (Int) -> String = { Ui.digits(this, it) }, save: (SharedPreferences.Editor.(Int) -> Unit)? = null) {
        val v = LayoutInflater.from(this).inflate(R.layout.pref_slider, to, false)
        v.findViewById<TextView>(android.R.id.title).setText(title)
        v.findViewById<TextView>(android.R.id.summary).visibility = View.GONE
        v.findViewById<ImageView>(android.R.id.icon).setImageDrawable(PrefIcons.tile(this, icon, tone))
        val pill = v.findViewById<TextView>(R.id.slider_value)
        val s = v.findViewById<Slider>(R.id.slider)
        val now = p.getInt(key, def).coerceIn(min, max)
        s.valueFrom = min.toFloat(); s.valueTo = max.toFloat(); s.stepSize = 1f; s.value = now.toFloat()
        s.setLabelFormatter { show(it.toInt()) }
        pill.text = show(now)
        fun commit(x: Int) = edit(false) { if (save != null) save(x) else putInt(key, x) }
        var tracking = false
        s.addOnChangeListener { sl, value, user ->
            pill.text = show(value.toInt())
            if (!user) return@addOnChangeListener
            sl.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (tracking) { live[key] = value.toInt(); refresh() } else commit(value.toInt())
        }
        s.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(sl: Slider) { tracking = true }
            override fun onStopTrackingTouch(sl: Slider) { tracking = false; commit(sl.value.toInt()) }
        })
        to.addView(v)
    }

    private fun switch(to: LinearLayout, key: String, title: Int, sub: Int, icon: Int, tone: Ui.Tone, def: Boolean) {
        val v = LayoutInflater.from(this).inflate(R.layout.pref_row, to, false)
        v.findViewById<TextView>(android.R.id.title).setText(title)
        v.findViewById<TextView>(android.R.id.summary).apply { if (sub == 0) visibility = View.GONE else setText(sub) }
        v.findViewById<ImageView>(android.R.id.icon).setImageDrawable(PrefIcons.tile(this, icon, tone))
        val sw = MaterialSwitch(this).apply { isChecked = p.getBoolean(key, def); isClickable = false; isFocusable = false }
        v.findViewById<LinearLayout>(android.R.id.widget_frame).addView(sw)
        v.setOnClickListener {
            sw.isChecked = !sw.isChecked
            val on = sw.isChecked
            // let the thumb travel before the rows below change
            v.postDelayed({ edit { putBoolean(key, on) } }, 150)
        }
        to.addView(v)
    }

    private fun <T> segments(to: LinearLayout, items: List<Pair<T, String>>, now: T, topGap: Float = 0f, pick: (T) -> Unit) {
        val g = MaterialButtonToggleGroup(this)
        g.isSingleSelection = true; g.isSelectionRequired = true
        for ((v, label) in items) {
            val b = LayoutInflater.from(this).inflate(R.layout.item_segment, g, false) as MaterialButton
            b.id = View.generateViewId(); b.text = label; b.tag = v
            g.addView(b)
            if (v == now) g.check(b.id)
        }
        g.addOnButtonCheckedListener { _, id, on ->
            @Suppress("UNCHECKED_CAST")
            if (on) (g.findViewById<View>(id).tag as T).let { if (it != now) g.postDelayed({ pick(it) }, 120) }
        }
        to.addView(g, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(topGap) })
    }

    // -------------------------------------------------------------- themes
    private fun boardCard(name: String, values: Map<String, Any?>, on: Boolean, more: (() -> Unit)?, pick: () -> Unit): View {
        val m = MapPrefs(values)
        val lk = KbLook.from(m, night(), AppColor.seed(p))
        val card = MaterialCardView(this)
        card.radius = dp(20f).toFloat(); card.cardElevation = 0f
        card.setCardBackgroundColor(mat(R.attr.hkCard))
        card.strokeWidth = dp(if (on) 2.5f else 1f)
        card.strokeColor = if (on) mat(androidx.appcompat.R.attr.colorPrimary) else mat(R.attr.hkCardStroke)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(MiniBoard(this, lk))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12f), dp(9f), dp(10f), dp(10f)) }
        row.addView(TextView(this).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Hk_RowTitle)
            text = name; textSize = 13.5f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (on) row.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_m_check_circle)
            imageTintList = ColorStateList.valueOf(mat(androidx.appcompat.R.attr.colorPrimary))
        }, LinearLayout.LayoutParams(dp(20f), dp(20f)))
        if (more != null) row.addView(iconButton(R.drawable.ic_m_more, R.string.studio_more) { more() }.apply {
            val q = dp(4f); setPadding(q, q, q, q)
        }, LinearLayout.LayoutParams(dp(28f), dp(28f)))
        col.addView(row)
        card.addView(col)
        card.contentDescription = name
        card.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); pick() }
        if (more != null) card.setOnLongClickListener { more(); true }
        return card
    }

    private fun grid(cards: List<View>) {
        val cols = if (resources.configuration.screenWidthDp >= 700) 3 else 2
        for (chunk in cards.chunked(cols)) {
            val row = LinearLayout(this)
            for (i in 0 until cols) {
                val v = chunk.getOrNull(i) ?: View(this)
                row.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(12f) })
            }
            panel.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
        }
    }

    private fun themes() {
        val user = p.getString(UserThemes.PREF, null)
        val now = themeId()
        heading(R.string.studio_ready, first = true)
        val names = resources.getStringArray(R.array.theme_names)
        grid(resources.getStringArray(R.array.theme_values).mapIndexed { i, id ->
            boardCard(names[i].removeSuffix("✦").trim(), ThemePresets.read(this, id), user == null && id == now, null) {
                change { ThemePresets.choose(this, id) }
            }
        })
        if (now == KbLook.DYNAMIC) dynamicCard()

        heading(R.string.studio_mine, R.string.studio_mine_sub)
        val saved = UserThemes.list(this).map { t ->
            boardCard(t.name, t.values, t.id == user, { savedMenu(t) }) { change { UserThemes.apply(this, t.values, t.id) } }
        }
        grid(saved + saveCard())
    }

    private fun saveCard(): View {
        val card = MaterialCardView(this)
        card.radius = dp(20f).toFloat(); card.cardElevation = 0f; card.strokeWidth = 0
        card.setCardBackgroundColor(mat(com.google.android.material.R.attr.colorSecondaryContainer))
        val fg = mat(com.google.android.material.R.attr.colorOnSecondaryContainer)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; minimumHeight = dp(140f) }
        col.addView(ImageView(this).apply { setImageResource(R.drawable.ic_m_save); imageTintList = ColorStateList.valueOf(fg) },
            LinearLayout.LayoutParams(dp(30f), dp(30f)))
        col.addView(TextView(this).apply {
            setText(R.string.studio_save); setTextColor(fg); textSize = 13.5f; gravity = Gravity.CENTER
            setPadding(dp(10f), dp(10f), dp(10f), 0)
        })
        card.addView(col)
        card.setOnClickListener { saveDialog(null) }
        return card
    }

    private fun saveDialog(rename: UserThemes.Saved?) {
        val f = EditText(this)
        f.setText(rename?.name ?: getString(R.string.studio_name, Ui.digits(this, UserThemes.list(this).size + 1)))
        f.setSingleLine(); f.selectAll()
        f.filters = arrayOf(android.text.InputFilter.LengthFilter(30))
        val box = FrameLayout(this).apply { setPadding(dp(22f), dp(10f), dp(22f), 0); addView(f) }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (rename == null) R.string.studio_save else R.string.studio_rename)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = f.text.toString().trim().ifEmpty { getString(R.string.studio_mine) }
                if (rename != null) UserThemes.save(this, name, rename.values, rename.id)
                else {
                    val id = UserThemes.save(this, name, UserThemes.current(this))
                    p.edit().putString(UserThemes.PREF, id).apply()
                    toast(getString(R.string.studio_saved, name))
                }
                open(THEMES)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun savedMenu(t: UserThemes.Saved) {
        val items = arrayOf(getString(R.string.studio_update), getString(R.string.studio_rename), getString(R.string.studio_delete))
        MaterialAlertDialogBuilder(this).setTitle(t.name).setItems(items) { _, i ->
            when (i) {
                0 -> {
                    UserThemes.save(this, t.name, UserThemes.current(this), t.id)
                    p.edit().putString(UserThemes.PREF, t.id).apply()
                    toast(getString(R.string.studio_saved, t.name)); showTool(false); refresh()
                }
                1 -> saveDialog(t)
                2 -> MaterialAlertDialogBuilder(this).setMessage(getString(R.string.studio_delete_q, t.name))
                    .setPositiveButton(R.string.studio_delete) { _, _ ->
                        UserThemes.delete(this, t.id)
                        if (p.getString(UserThemes.PREF, null) == t.id) p.edit().remove(UserThemes.PREF).apply()
                        showTool(false); refresh()
                    }
                    .setNegativeButton(android.R.string.cancel, null).show()
            }
        }.show()
    }

    // ------------------------------------------------------------- colours
    /** What the dynamic theme is made from: the app's colour, and how strong. */
    private fun dynamicCard(first: Boolean = false) {
        heading(R.string.dyn_colour, R.string.dyn_colour_sub, first)
        val c = card()
        AccentPicker.fill(c, this) { work -> change { work() } }
        segments(c, listOf("vivid" to getString(R.string.dyn_vivid), "soft" to getString(R.string.dyn_soft)),
            p.getString("dyn_tone", "vivid") ?: "vivid", 14f) { v -> edit { putString("dyn_tone", v) } }
    }

    private fun dot(v: TextView, color: Int) {
        val s = dp(18f)
        val d = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.OVAL
            setColor(color or (0xFF shl 24)); setSize(s, s); setStroke(dp(1.5f), ColorUtils.setAlphaComponent(v.currentTextColor, 0x50))
            setBounds(0, 0, s, s)
        }
        v.setCompoundDrawablesRelative(d, null, null, null)
    }

    private fun colours() {
        if (themeId() == KbLook.DYNAMIC) dynamicCard(true)
        heading(R.string.studio_parts, R.string.studio_parts_sub, first = panel.childCount == 0)

        // ---- the parts of a keyboard, each with the colour it has now
        val lk = look()
        val row = LinearLayout(this)
        val made = ArrayList<Pair<Part, TextView>>()
        var current: View? = null
        for (part in parts) {
            val on = part.key == st.part
            val t = TextView(this).apply {
                setText(part.label)
                textSize = 13.5f; gravity = Gravity.CENTER_VERTICAL; maxLines = 1
                compoundDrawablePadding = dp(8f)
                setPadding(dp(12f), 0, dp(14f), 0)
                val fg = mat(if (on) com.google.android.material.R.attr.colorOnPrimary else com.google.android.material.R.attr.colorOnSurface)
                setTextColor(fg)
                background = KbChrome.ripple(KbChrome.flat(
                    if (on) mat(androidx.appcompat.R.attr.colorPrimary) else mat(R.attr.hkCard), dp(20f).toFloat(),
                    mat(R.attr.hkCardStroke), if (on) 0 else dp(1f)), fg, dp(20f).toFloat())
                setOnClickListener { st.part = part.key; st.second = false; showTool(false); refresh() }
            }
            dot(t, part.color(lk))
            if (on) current = t
            made.add(part to t)
            row.addView(t, LinearLayout.LayoutParams(-2, dp(40f)).apply { marginEnd = dp(8f) })
        }
        chips = made
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; clipToPadding = false; addView(row) }
        panel.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })
        current?.let { v -> hs.post { hs.scrollTo((v.left - (hs.width - v.width) / 2).coerceAtLeast(0), 0) } }

        val part = parts.first { it.key == st.part }
        val c = card()
        val custom = p.getBoolean("col_custom", false)
        val two = part.gradient && custom && p.contains(part.key) && KbLook.gradientOn(p, part.key)
        if (!two) st.second = false
        if (part.gradient) {
            segments(c, listOf(false to getString(R.string.fill_one), true to getString(R.string.fill_two)), two) { on -> setGradient(part, on) }
            if (two) {
                segments(c, listOf(false to getString(R.string.pref_col_first).trim(), true to getString(R.string.pref_col_second).trim()), st.second, 10f) {
                    st.second = it; showTool(false)
                }
            }
        }
        val key = if (st.second) part.key + "_grad" else part.key
        val shown = if (st.second) p.getInt(key, 0) else part.color(lk)
        fun swatches(title: Int, colors: IntArray, withCustom: Boolean) {
            c.addView(TextView(this).apply {
                TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Hk_Caption)
                setText(title); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4f), dp(12f), dp(4f), dp(4f)) })
            c.addView(SwatchGrid(this, colors, 38f, withCustom, round = false,
                onCustom = {
                    ColorSheet.show(this, getString(part.label), shown, part.alpha,
                        onLive = { v -> liveColor(key, v) },
                        onCancel = { live.clear(); refresh() }) { v -> setColor(key, v) }
                }) { v -> setColor(key, v) }.also { it.chosen = shown })
        }
        swatches(R.string.swatch_theme, themeTones(), true)
        swatches(R.string.swatch_all, SwatchGrid.PALETTE, false)
        if (two) {
            val style = p.getString(part.key + "_grad_style", "linear") ?: "linear"
            segments(c, listOf("linear" to getString(R.string.grad_linear), "radial" to getString(R.string.grad_radial), "sweep" to getString(R.string.grad_sweep)), style, 14f) {
                edit { putString(part.key + "_grad_style", it) }
            }
            if (style == "linear") segments(c, listOf("v" to "↓", "h" to "→", "d1" to "↘", "d2" to "↗"),
                p.getString(part.key + "_grad_dir", "v") ?: "v", 10f) { edit { putString(part.key + "_grad_dir", it) } }
        }
        if (part.key == "col_stroke" && look().strokeDp == 0f) c.addView(TextView(this).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Hk_Caption)
            setText(R.string.stroke_note); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4f), dp(12f), dp(4f), 0) })
        if (custom && p.contains(part.key)) c.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            setText(R.string.part_reset); setIconResource(R.drawable.ic_m_restore)
            setOnClickListener { resetPart(part) }
        }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6f) })
    }

    /** Ten steps of the app's colour, light to dark, so matching colours are
     *  always at hand. */
    @SuppressLint("RestrictedApi")
    private fun themeTones(): IntArray {
        val t = AccentScheme.Tones(AppColor.seed(p))
        return doubleArrayOf(96.0, 90.0, 80.0, 70.0, 60.0, 50.0, 40.0, 30.0, 20.0, 10.0, 4.0).map { t.accent.getHct(it).toInt() }.toIntArray()
    }

    /** First colour of one's own on a plain theme: start from a clean slate,
     *  not from colours left over from an earlier theme. */
    private fun SharedPreferences.Editor.own() {
        if (!p.getBoolean("col_custom", false)) {
            for (k in ThemePresets.COLOR_KEYS) remove(k)
            putBoolean("col_custom", true)
        }
    }

    private fun liveColor(key: String, v: Int) {
        live["col_custom"] = true
        live[key] = v
        refresh()
    }

    private fun setColor(key: String, v: Int) = edit { own(); putInt(key, v) }

    private fun setGradient(part: Part, on: Boolean) = edit {
        val lk = look()
        val now = part.color(lk)
        own()
        putInt(part.key, now)
        putString(part.key + "_mode", if (on) "2" else "1")
        putBoolean(part.key + "_grad_on", on)
        if (on && !p.contains(part.key + "_grad")) {
            // a second colour that works at once: the first, leaning to the accent
            putInt(part.key + "_grad", ColorUtils.blendARGB(now, if (KbLook.luminance(now) > 0.5) lk.accent else KbLook.on(now), 0.28f))
        }
        st.second = on
    }

    private fun resetPart(part: Part) = edit {
        val own = ThemePresets.read(this@DesignStudioActivity, themeId())
        for (k in ThemePresets.COLOR_KEYS) if (k == part.key || part.gradient && k.startsWith(part.key + "_")) {
            when (val v = own[k]) {
                is Int -> putInt(k, v); is String -> putString(k, v); is Boolean -> putBoolean(k, v)
                else -> remove(k)
            }
        }
    }

    // --------------------------------------------------------------- shape
    private fun shape() {
        heading(R.string.shape_quick, first = true)
        val row = LinearLayout(this)
        val now = p.getInt("corner_radius", 6)
        val lk = look()
        for ((i, x) in listOf(2 to R.string.shape_square, 8 to R.string.shape_soft, 14 to R.string.shape_round, 24 to R.string.shape_pill).withIndex()) {
            val (r, label) = x
            val on = now == r
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(0, dp(12f), 0, dp(10f)) }
            val key = View(this).apply { background = KbChrome.shape(lk.fn, dp(minOf(r.toFloat(), 18f)).toFloat()) }
            cell.addView(key, LinearLayout.LayoutParams(dp(38f), dp(42f)))
            cell.addView(TextView(this).apply { setText(label); textSize = 12.5f; gravity = Gravity.CENTER; setPadding(0, dp(8f), 0, 0)
                setTextColor(mat(com.google.android.material.R.attr.colorOnSurface)) })
            cell.background = KbChrome.ripple(KbChrome.flat(mat(R.attr.hkCard), dp(18f).toFloat(),
                if (on) mat(androidx.appcompat.R.attr.colorPrimary) else mat(R.attr.hkCardStroke), dp(if (on) 2.5f else 1f)),
                mat(com.google.android.material.R.attr.colorOnSurface), dp(18f).toFloat())
            cell.setOnClickListener { edit { putInt("corner_radius", r) } }
            row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8f) })
        }
        panel.addView(row)
        heading(R.string.shape_keys)
        val a = card(false)
        slider(a, "corner_radius", R.string.pref_corner_radius, R.drawable.ic_m_corner, Ui.Tone.CYAN, 0, 24, 6)
        slider(a, "key_gap", R.string.pref_key_gap, R.drawable.ic_m_grid, Ui.Tone.BLUE, 0, 8, 2)
        heading(R.string.shape_depth)
        val b = card(false)
        slider(b, "key_shadow", R.string.shape_shadow, R.drawable.ic_m_contrast, Ui.Tone.INDIGO, 0, 12, 0)
        // older themes only know an on/off border: that is one dp here
        if (!p.contains("stroke_w") && p.getBoolean("key_border", false)) p.edit().putInt("stroke_w", 4).apply()
        slider(b, "stroke_w", R.string.shape_stroke, R.drawable.ic_m_border, Ui.Tone.TEAL, 0, 12, 0) { v ->
            putInt("stroke_w", v); putBoolean("key_border", v > 0)
        }
        nav(b, R.string.shape_stroke_colour, R.drawable.ic_m_palette, Ui.Tone.PINK) { jumpTo("col_stroke") }
    }

    private fun nav(to: LinearLayout, title: Int, icon: Int, tone: Ui.Tone, click: () -> Unit) {
        val v = LayoutInflater.from(this).inflate(R.layout.pref_row, to, false)
        v.findViewById<TextView>(android.R.id.title).setText(title)
        v.findViewById<TextView>(android.R.id.summary).visibility = View.GONE
        v.findViewById<ImageView>(android.R.id.icon).setImageDrawable(PrefIcons.tile(this, icon, tone))
        v.findViewById<LinearLayout>(android.R.id.widget_frame).addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_m_chevron)
            imageTintList = ColorStateList.valueOf(mat(com.google.android.material.R.attr.colorOnSurfaceVariant))
        }, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        v.setOnClickListener { click() }
        to.addView(v)
    }

    // ---------------------------------------------------------------- size
    private fun size() {
        heading(R.string.size_portrait, first = true)
        val a = card(false)
        slider(a, "key_height", R.string.pref_key_height, R.drawable.ic_m_height, Ui.Tone.VIOLET, 36, 100, 72)
        if (p.getBoolean("arrows", false))
            slider(a, "arrow_height", R.string.pref_arrow_height, R.drawable.ic_m_arrows, Ui.Tone.INDIGO, 50, 150, 69)
        heading(R.string.size_landscape)
        val b = card(false)
        slider(b, "land_height_pct", R.string.pref_key_height_land, R.drawable.ic_m_landscape, Ui.Tone.INDIGO, 70, 130, 100, { Ui.digits(this, it) + "%" })
        switch(b, "split_landscape", R.string.pref_split_land, R.string.pref_split_land_sum, R.drawable.ic_m_landscape, Ui.Tone.TEAL, true)
        heading(R.string.cat_bottom_space)
        val c = card(false)
        switch(c, "nav_gap_auto", R.string.pref_nav_gap_auto, R.string.pref_nav_gap_auto_sum, R.drawable.ic_m_bottom_bar, Ui.Tone.ORANGE, true)
        if (!p.getBoolean("nav_gap_auto", true))
            slider(c, "bottom_gap", R.string.pref_bottom_gap, R.drawable.ic_m_align_bottom, Ui.Tone.ROSE, 0, 48, 10)
    }

    // ---------------------------------------------------------------- text
    private fun text() {
        heading(R.string.text_font, first = true)
        segments(card(), listOf(false to getString(R.string.font_system), true to getString(R.string.font_vazir)),
            p.getBoolean("key_font_vazir", false)) { edit { putBoolean("key_font_vazir", it) } }
        val pct = { v: Int -> Ui.digits(this, v) + "%" }
        heading(R.string.text_letters)
        val a = card(false)
        slider(a, "font_scale", R.string.pref_font_scale, R.drawable.ic_m_format_size, Ui.Tone.TEAL, 35, 130, 64, pct)
        switch(a, "preview", R.string.pref_preview, 0, R.drawable.ic_m_zoom, Ui.Tone.BLUE, true)
        heading(R.string.text_hints)
        val b = card(false)
        switch(b, "hints", R.string.pref_hints, R.string.pref_hints_sum, R.drawable.ic_m_label, Ui.Tone.GREEN, true)
        if (p.getBoolean("hints", true)) slider(b, "hint_scale", R.string.pref_hint_scale, R.drawable.ic_m_text_fields, Ui.Tone.AMBER, 40, 150, 96, pct)
        heading(R.string.text_strip)
        slider(card(false), "sugg_font", R.string.pref_sugg_font, R.drawable.ic_m_short_text, Ui.Tone.ORANGE, 13, 24, 17)
    }

    // =============================================================== files
    private fun importFrom(u: Uri) {
        try {
            val text = contentResolver.openInputStream(u)?.use { it.bufferedReader().readText().take(200_000) } ?: return
            val m = ThemeText.parse(text)
            if (m.keys.none { it in ThemePresets.VISUAL_KEYS || it == "theme" }) { toast(getString(R.string.studio_bad_file)); return }
            change { UserThemes.apply(this, m, null) }
            toast(getString(R.string.done))
        } catch (e: Exception) { toast(e.message ?: "error") }
    }

    private fun exportTo(u: Uri) {
        try {
            contentResolver.openOutputStream(u)?.bufferedWriter()?.use { it.write(ThemeText.write(UserThemes.current(this))) }
            toast(getString(R.string.done))
        } catch (e: Exception) { toast(e.message ?: "error") }
    }

    companion object {
        private const val TOOL = "tool"
        const val THEMES = "themes"
        const val COLOURS = "colours"
        const val SHAPE = "shape"
        const val SIZE = "size"
        const val TEXT = "text"

        fun intent(c: Context, tool: String): Intent = Intent(c, DesignStudioActivity::class.java).putExtra(TOOL, tool)
    }
}

/** The app's primary colour as swatches: the ten presets and any other. */
object AccentPicker {
    /** [apply] wraps the change, so the studio can make it undoable. */
    fun fill(to: LinearLayout, a: android.app.Activity, apply: (() -> Unit) -> Unit) {
        val seeds = AppColor.PRESETS.map { it.seed }.toIntArray()
        val grid = SwatchGrid(a, seeds, 46f, custom = true, round = true, onCustom = {
            ColorSheet.show(a, a.getString(R.string.accent_title), AppColor.seed(a), false) { v -> apply { AppColor.setCustom(a, v) } }
        }) { v -> apply { AppColor.setPreset(a, AppColor.PRESETS.first { it.seed == v }.id) } }
        grid.chosen = AppColor.seed(a)
        grid.contentDescription = a.getString(R.string.accent_title)
        to.addView(grid, LinearLayout.LayoutParams(-1, -2))
    }
}
