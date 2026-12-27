package com.elyas.multiling

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.tukaani.xz.XZInputStream

/**
 * The complete emoji catalogue (every emoji in the Unicode standard, ~3500
 * counting skin tones) lives in `assets/emoji.txt.xz` — LZMA2-compressed so
 * it costs the APK ~43 KB instead of ~190 KB. It is decoded once, lazily, the
 * first time the emoji panel or emoji search is opened.
 *
 * Line format inside the archive:
 *     `<0x01><tabEmoji>`              starts a category
 *     `<emoji>\t<tags>`                an entry
 *     `<emoji>\t<tags>\t<v1 v2 …>`     an entry whose long-press offers the
 *                                      five skin-tone variants
 * Tags mix English, Farsi and Arabic words so search works in any of the
 * languages our users type in.
 *
 * The category marker has to be a control character: the keycap emoji `#️⃣`
 * starts with a literal '#', so a '#' marker ate it as a header.
 */
object EmojiData {

    /** starts a category line — see the note on '#' above */
    private const val CAT_MARK = '\u0001'

    /** tab emoji -> the emoji shown in that tab, in official Unicode order */
    private var cats: List<Pair<String, List<String>>>? = null

    /** base emoji -> its skin-tone variants (long-press menu) */
    private var variantMap: Map<String, List<String>> = emptyMap()

    /** base emoji -> its space-separated search tags */
    private var tagMap: Map<String, String> = emptyMap()

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (cats != null) return
        val out = ArrayList<Pair<String, ArrayList<String>>>()
        val variants = HashMap<String, List<String>>()
        val tags = LinkedHashMap<String, String>()
        try {
            XZInputStream(context.assets.open("emoji.txt.xz"))
                .bufferedReader().forEachLine { line ->
                    if (line.isEmpty()) return@forEachLine
                    if (line[0] == CAT_MARK) {
                        out.add(line.substring(1) to ArrayList<String>())
                        return@forEachLine
                    }
                    val parts = line.split('\t')
                    if (parts.size < 2 || out.isEmpty()) return@forEachLine
                    val e = parts[0]
                    out[out.size - 1].second.add(e)
                    tags[e] = parts[1]
                    if (parts.size >= 3 && parts[2].isNotEmpty()) {
                        variants[e] = parts[2].split(' ').filter { it.isNotEmpty() }
                    }
                }
        } catch (_: Exception) {
        }
        variantMap = variants
        tagMap = tags
        cats = if (out.isEmpty()) FALLBACK
        else out.map { (tab, list) -> tab to list.toList() }
    }

    fun categories(context: Context): List<Pair<String, List<String>>> {
        ensureLoaded(context)
        return cats ?: FALLBACK
    }

    /** the five skin-tone forms of [emoji], or empty when it has none */
    fun variantsOf(context: Context, emoji: String): List<String> {
        ensureLoaded(context)
        return variantMap[emoji] ?: emptyList()
    }

    /** every emoji with its search tags, in catalogue order */
    fun searchIndex(context: Context): Map<String, String> {
        ensureLoaded(context)
        return tagMap
    }

    /** tiny built-in set, used only if the asset is missing or corrupt */
    private val FALLBACK: List<Pair<String, List<String>>> = listOf(
        "😀" to listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🙂", "😉", "😊",
            "😍", "😘", "😗", "😋", "😛", "🤔", "😐", "😒", "🙄", "😪",
            "😴", "😷", "🤒", "😎", "😕", "😟", "😢", "😭", "😡", "😠"
        ),
        "👍" to listOf(
            "👍", "👎", "👌", "✌️", "🤝", "👏", "🙌", "🤲", "🙏", "💪",
            "👀", "👶", "🧒", "👨", "👩", "🧓", "🧕", "👪", "🚶", "🏃"
        ),
        "🐻" to listOf(
            "🐶", "🐱", "🐭", "🐰", "🐻", "🐯", "🦁", "🐸", "🐝", "🦋",
            "🌲", "🌿", "🌷", "🌹", "🌞", "🌙", "⭐", "✨", "🔥", "🌊"
        ),
        "🍔" to listOf(
            "🍎", "🍌", "🍇", "🍉", "🍅", "🍞", "🍔", "🍕", "🍛", "🍜",
            "🍩", "🍰", "☕", "🍵", "🥛", "🥂"
        ),
        "⚽" to listOf(
            "⚽", "🏀", "🏏", "🏐", "🏆", "🥇", "🎯", "🎮", "🎵", "🎨"
        ),
        "🚗" to listOf(
            "🚗", "🚕", "🚌", "🚓", "🚑", "🚲", "✈️", "🚀", "⛵", "🏠",
            "🏥", "🏫", "🕌", "🕋", "⛰️", "🌅"
        ),
        "💡" to listOf(
            "⌚", "📱", "💻", "📷", "☎️", "💡", "🔑", "🔒", "💰", "💳",
            "📚", "✏️", "📝", "✂️", "🎁", "💊"
        ),
        "❤" to listOf(
            "❤️", "🧡", "💛", "💚", "💙", "💜", "💔", "💕", "☪️", "✅",
            "❌", "❗", "❓", "⚠️", "💯", "🔝"
        ),
        "🏳" to listOf(
            "🏳️", "🏁", "🚩", "🇦🇫", "🇵🇰", "🇮🇷", "🇸🇦", "🇹🇷", "🇺🇸", "🇬🇧"
        )
    )
}

/**
 * One emoji in the grid. Draws a small triangle in the bottom-right corner
 * when the emoji has skin-tone forms behind a long-press — the same hint
 * Gboard and Samsung use for "there is more under this key".
 */
class EmojiCell(context: Context) : TextView(context) {
    var hasMore: Boolean = false
        set(value) {
            if (field != value) { field = value; invalidate() }
        }
    var markColor: Int = 0x99FFFFFF.toInt()

    private val markPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val markPath = android.graphics.Path()

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        if (!hasMore) return
        val d = resources.displayMetrics.density
        val size = 4.5f * d
        val pad = 2.5f * d
        val r = width - pad
        val b = height - pad
        markPath.reset()
        markPath.moveTo(r, b - size)
        markPath.lineTo(r, b)
        markPath.lineTo(r - size, b)
        markPath.close()
        markPaint.color = markColor
        canvas.drawPath(markPath, markPaint)
    }
}

/**
 * The emoji and kaomoji page: every family in one continuous, scrolling
 * list under its own heading, with a rail of tabs that follows the scroll
 * and jumps to a family when tapped. Recents come first.
 */
@android.annotation.SuppressLint("ViewConstructor")
class GlyphPage(
    context: Context,
    private val lk: KbLook,
    private val categories: List<Pair<String, List<String>>>,
    private val titles: List<String>,
    private val recentsKey: String,
    /** kaomoji may contain commas, so their recents use a control char */
    private val recentsSep: Char,
    private val columns: Int,
    private val itemTextSize: Float,
    /** kaomoji sit on cards and have no skin tones */
    private val cards: Boolean,
    private val dock: View,
    private val searchHint: String?,
    private val onGlyph: (String) -> Unit,
    private val onSearch: () -> Unit
) : LinearLayout(context) {

    private class Head(val title: String)

    private fun dp(v: Float) = KbChrome.dp(context, v)
    private val rows = ArrayList<Any>()
    /** where each tab's heading sits in [rows] */
    private val starts = ArrayList<Int>()
    private val list = RecyclerView(context)
    private val lm = GridLayoutManager(context, columns)
    private var tonePopup: PopupWindow? = null
    private lateinit var rail: TabRail

    private inner class Holder(v: View) : RecyclerView.ViewHolder(v)

    private val adapter = object : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Head) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            if (type == 0) return Holder(TextView(context).apply {
                textSize = 12.5f
                setTypeface(Fonts.get(context), android.graphics.Typeface.BOLD)
                setTextColor(lk.hint)
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                textDirection = View.TEXT_DIRECTION_LOCALE
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                layoutDirection = View.LAYOUT_DIRECTION_LOCALE
                setPadding(dp(8f), dp(6f), dp(8f), dp(2f))
                layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, dp(30f))
            })
            return Holder(EmojiCell(context).apply {
                maxLines = 1
                gravity = Gravity.CENTER
                textSize = itemTextSize
                markColor = lk.hint
                val r = KbChrome.radius(context, lk)
                if (cards) {
                    setTextColor(lk.onCard)
                    background = KbChrome.ripple(KbChrome.flat(lk.card, r), lk.accent, r)
                    layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, dp(44f))
                        .apply { setMargins(dp(3f), dp(3f), dp(3f), dp(3f)) }
                } else {
                    setTextColor(lk.text)
                    background = KbChrome.ripple(null, lk.accent, r)
                    layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, dp(46f))
                }
                stateListAnimator = android.animation.AnimatorInflater.loadStateListAnimator(context, R.animator.press_scale)
            })
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            val it = rows[position]
            val tv = h.itemView as TextView
            if (it is Head) { tv.text = it.title; return }
            val e = it as String
            tv.text = e
            tv.setOnClickListener { pick(e) }
            val tones = if (cards) emptyList() else EmojiData.variantsOf(context, e)
            // the corner mark tells the user this emoji has skin-tone forms
            (tv as EmojiCell).hasMore = tones.isNotEmpty()
            if (tones.isEmpty()) { tv.setOnLongClickListener(null); tv.isLongClickable = false }
            else tv.setOnLongClickListener { showTones(tv, tones); true }
        }
    }

    init {
        orientation = VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setBackgroundColor(lk.bg)

        val recent = loadRecents()
        val tabs = ArrayList<View>()
        fun tab(v: View) { tabs.add(v) }
        fun family(title: String, items: List<String>) {
            starts.add(rows.size)
            rows.add(Head(title))
            rows.addAll(items)
        }
        if (recent.isNotEmpty()) {
            family(context.getString(R.string.page_recent), recent)
            tab(android.widget.ImageView(context).apply {
                setImageDrawable(KbChrome.icon(context, R.drawable.ic_key_recent, lk.text))
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                setPadding(0, dp(9f), 0, dp(9f))
            })
        }
        for ((i, c) in categories.withIndex()) {
            family(titles.getOrNull(i) ?: c.first, c.second)
            tab(TextView(context).apply {
                text = c.first
                maxLines = 1
                gravity = Gravity.CENTER
                textSize = if (cards) 13f else 18f
                typeface = Fonts.get(context)
                setTextColor(lk.text)
                if (cards) setPadding(dp(8f), 0, dp(8f), 0)
            })
        }

        if (searchHint != null) {
            // a full-width field reads as "search here" at a glance
            val f = TextView(context).apply {
                text = searchHint
                textSize = 14f
                typeface = Fonts.get(context)
                setTextColor(lk.onCardDim)
                gravity = Gravity.CENTER_VERTICAL
                setCompoundDrawables(KbChrome.icon(context, R.drawable.ic_key_search, lk.onCardDim, dp(18f)), null, null, null)
                compoundDrawablePadding = dp(8f)
                setPadding(dp(14f), 0, dp(14f), 0)
                val r = dp(19f).toFloat()
                background = KbChrome.ripple(KbChrome.flat(lk.card, r), lk.accent, r)
                setOnClickListener { onSearch() }
            }
            addView(f, LayoutParams(LayoutParams.MATCH_PARENT, dp(38f)).apply { setMargins(dp(8f), dp(6f), dp(8f), dp(2f)) })
        }

        rail = TabRail(context, lk, tabs, if (cards) 58f else 36f) { i ->
            rail.select(i)
            jumping = true
            lm.scrollToPositionWithOffset(starts[i], 0)
            list.post { jumping = false }
        }
        addView(rail, LayoutParams(LayoutParams.MATCH_PARENT, dp(42f)).apply { setMargins(dp(4f), dp(2f), dp(4f), 0) })

        lm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (rows[position] is Head) columns else 1
        }
        list.layoutManager = lm
        list.adapter = adapter
        list.setHasFixedSize(true)
        list.itemAnimator = null
        list.clipToPadding = false
        list.overScrollMode = View.OVER_SCROLL_NEVER
        list.setPadding(dp(6f), 0, dp(6f), dp(6f))
        list.recycledViewPool.setMaxRecycledViews(1, columns * 8)
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (jumping) return
                val at = lm.findFirstVisibleItemPosition()
                val i = starts.indexOfLast { it <= at }
                if (i >= 0) rail.select(i)
            }
        })
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(dock, LayoutParams(LayoutParams.MATCH_PARENT, dp(50f)))
        rail.select(0, animate = false)
    }

    private var jumping = false

    private fun pick(e: String) {
        onGlyph(e)
        addRecent(e)
    }

    /**
     * Long-press on an emoji that has skin tones opens the five variants in a
     * small row above the cell, the way Gboard and WhatsApp do it.
     */
    private fun showTones(anchor: View, tones: List<String>) {
        tonePopup?.dismiss()
        val row = LinearLayout(context)
        row.orientation = HORIZONTAL
        row.layoutDirection = View.LAYOUT_DIRECTION_LTR
        row.background = KbChrome.flat(lk.popup, dp(16f).toFloat())
        row.elevation = dp(8f).toFloat()
        val cell = dp(46f)
        for (t in tones) {
            val tv = TextView(context)
            tv.text = t
            tv.maxLines = 1
            tv.gravity = Gravity.CENTER
            tv.textSize = itemTextSize
            tv.background = KbChrome.ripple(null, lk.accent, dp(14f).toFloat())
            tv.setOnClickListener {
                tonePopup?.dismiss()
                tonePopup = null
                pick(t)
            }
            row.addView(tv, LayoutParams(cell, cell))
        }
        val width = cell * tones.size
        val pop = PopupWindow(row, width, cell, true)
        pop.isOutsideTouchable = true
        pop.isClippingEnabled = false
        pop.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        // keep the row on screen when the pressed cell is near either edge
        val maxX = maxOf(0, resources.displayMetrics.widthPixels - width)
        val x = (loc[0] + anchor.width / 2 - width / 2).coerceIn(0, maxX)
        // above the cell, except on the top row where there is no space
        val y = if (loc[1] >= cell) loc[1] - cell else loc[1] + anchor.height
        try {
            pop.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
            tonePopup = pop
        } catch (_: Exception) {
        }
    }

    // -------------------------------------------------------------- recents
    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(context)

    private fun loadRecents(): List<String> =
        (prefs().getString(recentsKey, "") ?: "").split(recentsSep).filter { it.isNotEmpty() }

    private fun addRecent(e: String) {
        val l = ArrayList(loadRecents())
        l.remove(e)
        l.add(0, e)
        while (l.size > 40) l.removeAt(l.size - 1)
        prefs().edit().putString(recentsKey, l.joinToString(recentsSep.toString())).apply()
    }
}
