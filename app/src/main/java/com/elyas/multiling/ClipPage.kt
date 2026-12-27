package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager

/**
 * The clipboard page: copied texts as cards of their own height, pinned ones
 * first. Tap inserts, the pin keeps a card, a swipe or a long press removes
 * it, and whatever was removed can be brought back for a few seconds.
 */
@SuppressLint("ViewConstructor")
class ClipPage(
    context: Context,
    private val lk: KbLook,
    private val store: ClipboardStore,
    dock: View,
    private val onPaste: (String) -> Unit,
    private val onTap: () -> Unit,
    private val onSettings: () -> Unit
) : LinearLayout(context) {

    private class Head(val title: String)
    private class Card(val clip: ClipboardStore.Clip, val pinned: Boolean)

    private fun dp(v: Float) = KbChrome.dp(context, v)
    private val rows = ArrayList<Any>()
    private val list = RecyclerView(context)
    private val count = TextView(context)
    private val empty = LinearLayout(context)
    private val undoBar = LinearLayout(context)
    private var undo: Pair<List<ClipboardStore.Clip>, List<ClipboardStore.Clip>>? = null
    /** the card whose actions a long press opened */
    private var open: String? = null

    private fun text(size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        textSize = size
        setTypeface(Fonts.get(context), if (bold) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(color)
    }

    private fun iconButton(res: Int, color: Int, tip: Int, click: () -> Unit) = ImageView(context).apply {
        setImageDrawable(KbChrome.icon(context, res, color))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = dp(9f)
        setPadding(p, p, p, p)
        background = KbChrome.ripple(null, lk.text, dp(19f).toFloat())
        contentDescription = context.getString(tip)
        setOnClickListener { onTap(); click() }
    }

    private inner class HeadHolder(val tv: TextView) : RecyclerView.ViewHolder(tv)

    private inner class CardHolder(val box: LinearLayout) : RecyclerView.ViewHolder(box) {
        val body = text(13.5f, lk.onCard).apply {
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_TEXT_START
            setLineSpacing(0f, 1.08f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(2f))
        }
        val kind = ImageView(context)
        val time = text(10.5f, lk.onCardDim).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val pin = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9f), dp(7f), dp(9f), dp(7f))
            background = KbChrome.ripple(null, lk.accent, dp(16f).toFloat())
        }
        val del = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9f), dp(7f), dp(9f), dp(7f))
            setImageDrawable(KbChrome.icon(context, R.drawable.ic_key_trash, RED))
            background = KbChrome.ripple(null, RED, dp(16f).toFloat())
        }

        init {
            box.orientation = VERTICAL
            box.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            val foot = LinearLayout(context)
            foot.gravity = Gravity.CENTER_VERTICAL
            foot.setPaddingRelative(dp(12f), 0, dp(2f), dp(1f))
            foot.addView(kind, LayoutParams(dp(13f), dp(13f)))
            foot.addView(time, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6f) })
            foot.addView(del, LayoutParams(dp(36f), dp(32f)))
            foot.addView(pin, LayoutParams(dp(36f), dp(32f)))
            box.addView(foot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            box.layoutParams = StaggeredGridLayoutManager.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                .apply { setMargins(dp(4f), dp(4f), dp(4f), dp(4f)) }
            box.stateListAnimator = android.animation.AnimatorInflater.loadStateListAnimator(context, R.animator.press_scale)
        }

        fun bind(c: Card) {
            val r = KbChrome.radius(context, lk)
            val isOpen = open == c.clip.text
            val bg = KbChrome.flat(lk.card, r,
                if (c.pinned || isOpen) lk.accent else lk.cardStroke, dp(if (c.pinned || isOpen) 1.5f else 1f))
            box.background = KbChrome.ripple(bg, lk.accent, r)
            body.text = c.clip.text.take(420).trim()
            kind.setImageDrawable(KbChrome.icon(context, kindOf(c.clip.text), lk.onCardDim))
            time.text = ago(c.clip.time)
            pin.setImageDrawable(KbChrome.icon(context, R.drawable.ic_key_pin,
                if (c.pinned) lk.accent else lk.onCardDim))
            pin.contentDescription = context.getString(if (c.pinned) R.string.clip_unpin else R.string.clip_pin)
            del.visibility = if (isOpen) View.VISIBLE else View.GONE
            box.setOnClickListener { onPaste(c.clip.text) }
            box.setOnLongClickListener {
                onTap()
                val was = open
                open = if (isOpen) null else c.clip.text
                for ((i, x) in rows.withIndex()) if (x is Card && (x.clip.text == was || x.clip.text == open)) adapter.notifyItemChanged(i)
                true
            }
            pin.setOnClickListener { onTap(); open = null; store.togglePin(c.clip); refresh() }
            del.setOnClickListener { onTap(); drop(c) }
        }
    }

    private val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Head) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            if (viewType == 1) CardHolder(LinearLayout(context))
            else HeadHolder(text(12.5f, lk.hint, true).apply {
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                setPadding(dp(8f), dp(8f), dp(8f), dp(2f))
                layoutParams = StaggeredGridLayoutManager.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { isFullSpan = true }
            })
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val r = rows[position]
            if (h is HeadHolder) h.tv.text = (r as Head).title else (h as CardHolder).bind(r as Card)
        }
    }

    init {
        orientation = VERTICAL
        // cards read in the app's own direction
        layoutDirection = View.LAYOUT_DIRECTION_LOCALE
        setBackgroundColor(lk.bg)

        val head = LinearLayout(context)
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPaddingRelative(dp(14f), dp(4f), dp(6f), 0)
        head.addView(text(16f, lk.text, true).apply { setText(R.string.clip_title) })
        count.apply {
            textSize = 11.5f
            typeface = Fonts.get(context)
            setTextColor(lk.text)
            gravity = Gravity.CENTER
            background = KbChrome.flat(lk.accentSoft, dp(11f).toFloat())
            setPadding(dp(9f), 0, dp(9f), 0)
        }
        head.addView(count, LayoutParams(LayoutParams.WRAP_CONTENT, dp(22f)).apply { marginStart = dp(10f) })
        head.addView(View(context), LayoutParams(0, 1, 1f))
        head.addView(iconButton(R.drawable.ic_m_tune, lk.text, R.string.clip_settings) { onSettings() }, LayoutParams(dp(40f), dp(38f)))
        head.addView(iconButton(R.drawable.ic_m_sweep, lk.text, R.string.clip_clear) {
            if (store.recent().isNotEmpty()) {
                remember()
                store.clear()
                refresh()
                offerUndo()
            }
        }, LayoutParams(dp(40f), dp(38f)))
        addView(head, LayoutParams(LayoutParams.MATCH_PARENT, dp(44f)))

        val stage = FrameLayout(context)
        val cols = if (resources.configuration.screenWidthDp >= 600) 3 else 2
        list.layoutManager = StaggeredGridLayoutManager(cols, StaggeredGridLayoutManager.VERTICAL)
        list.adapter = adapter
        list.clipToPadding = false
        list.setPadding(dp(6f), 0, dp(6f), dp(8f))
        list.overScrollMode = View.OVER_SCROLL_NEVER
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun getSwipeDirs(rv: RecyclerView, h: RecyclerView.ViewHolder) =
                if (h is CardHolder) super.getSwipeDirs(rv, h) else 0
            override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = false
            override fun onSwiped(h: RecyclerView.ViewHolder, dir: Int) {
                (rows.getOrNull(h.adapterPosition) as? Card)?.let { drop(it) }
            }
            override fun onChildDraw(c: android.graphics.Canvas, rv: RecyclerView, h: RecyclerView.ViewHolder,
                                     dX: Float, dY: Float, state: Int, active: Boolean) {
                h.itemView.alpha = 1f - (kotlin.math.abs(dX) / h.itemView.width).coerceIn(0f, 1f) * 0.8f
                super.onChildDraw(c, rv, h, dX, dY, state, active)
            }
            override fun clearView(rv: RecyclerView, h: RecyclerView.ViewHolder) {
                super.clearView(rv, h); h.itemView.alpha = 1f
            }
        }).attachToRecyclerView(list)
        stage.addView(list, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        empty.orientation = VERTICAL
        empty.gravity = Gravity.CENTER
        empty.addView(ImageView(context).apply {
            setImageDrawable(KbChrome.icon(context, R.drawable.ic_key_clipboard, lk.accent))
            background = KbChrome.flat(lk.accentSoft, dp(36f).toFloat())
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = dp(20f); setPadding(p, p, p, p)
        }, LayoutParams(dp(72f), dp(72f)))
        empty.addView(text(14f, lk.hint).apply {
            setText(R.string.clip_empty)
            gravity = Gravity.CENTER
            setPadding(dp(24f), dp(14f), dp(24f), 0)
        })
        stage.addView(empty, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        undoBar.gravity = Gravity.CENTER_VERTICAL
        undoBar.background = KbChrome.flat(lk.popup, dp(16f).toFloat())
        undoBar.elevation = dp(6f).toFloat()
        undoBar.setPaddingRelative(dp(16f), 0, dp(6f), 0)
        undoBar.addView(text(13f, lk.onPopup).apply { setText(R.string.clip_removed) }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        undoBar.addView(text(13f, lk.onAccent, true).apply {
            setText(R.string.clip_undo)
            gravity = Gravity.CENTER
            setPadding(dp(16f), 0, dp(16f), 0)
            background = KbChrome.ripple(KbChrome.flat(lk.accent, dp(12f).toFloat()), lk.onAccent, dp(12f).toFloat())
            setOnClickListener {
                onTap()
                undo?.let { (a, b) -> store.restore(a, b) }
                hideUndo()
                refresh()
            }
        }, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32f)))
        undoBar.visibility = View.GONE
        stage.addView(undoBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(44f), Gravity.BOTTOM)
            .apply { setMargins(dp(12f), 0, dp(12f), dp(8f)) })

        addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(dock, LayoutParams(LayoutParams.MATCH_PARENT, dp(50f)))
        refresh()
    }

    private fun drop(c: Card) {
        remember()
        open = null
        store.remove(c.clip)
        refresh()
        offerUndo()
    }

    private fun remember() { undo = store.recent() to store.pinned() }

    private val hide = Runnable { hideUndo() }

    private fun offerUndo() {
        undoBar.removeCallbacks(hide)
        undoBar.visibility = View.VISIBLE
        undoBar.alpha = 0f
        undoBar.translationY = dp(20f).toFloat()
        undoBar.animate().alpha(1f).translationY(0f).setDuration(180).withEndAction(null).start()
        undoBar.postDelayed(hide, 5000)
    }

    private fun hideUndo() {
        undoBar.removeCallbacks(hide)
        undo = null
        undoBar.animate().alpha(0f).translationY(dp(20f).toFloat()).setDuration(160)
            .withEndAction { undoBar.visibility = View.GONE }.start()
    }

    fun refresh() {
        val old = ArrayList(rows)
        val pinned = store.pinned()
        val recent = store.recent()
        rows.clear()
        if (pinned.isNotEmpty()) {
            rows.add(Head(context.getString(R.string.clip_pinned)))
            pinned.mapTo(rows) { Card(it, true) }
            if (recent.isNotEmpty()) rows.add(Head(context.getString(R.string.page_recent)))
        }
        recent.mapTo(rows) { Card(it, false) }
        fun id(x: Any) = if (x is Head) "h:" + x.title else "c:" + (x as Card).clip.text
        androidx.recyclerview.widget.DiffUtil.calculateDiff(object : androidx.recyclerview.widget.DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = rows.size
            override fun areItemsTheSame(a: Int, b: Int) = id(old[a]) == id(rows[b])
            override fun areContentsTheSame(a: Int, b: Int): Boolean {
                val x = old[a]; val y = rows[b]
                return x is Head || (x is Card && y is Card && x.pinned == y.pinned && x.clip.text != open)
            }
        }).dispatchUpdatesTo(adapter)
        count.text = "${Ui.digits(context, recent.size)} / ${Ui.digits(context, store.limit())}"
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun kindOf(t: String): Int {
        val s = t.trim()
        return when {
            s.length > 300 || s.isEmpty() -> R.drawable.ic_m_short_text
            LINK.containsMatchIn(s) && !s.contains(' ') -> R.drawable.ic_m_globe
            MAIL.matches(s) -> R.drawable.ic_m_at
            PHONE.matches(s) -> R.drawable.ic_m_call
            else -> R.drawable.ic_m_short_text
        }
    }

    private fun ago(t: Long): String {
        if (t <= 0) return ""
        val m = ((System.currentTimeMillis() - t) / 60000).coerceAtLeast(0).toInt()
        fun n(x: Int) = Ui.digits(context, x)
        return when {
            m < 1 -> context.getString(R.string.ago_now)
            m < 60 -> context.getString(R.string.ago_min, n(m))
            m < 60 * 24 -> context.getString(R.string.ago_hour, n(m / 60))
            else -> context.getString(R.string.ago_day, n(m / 1440))
        }
    }

    private companion object {
        val RED = 0xFFE5484D.toInt()
        val LINK = Regex("^(https?://|www\\.)", RegexOption.IGNORE_CASE)
        val MAIL = Regex("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$")
        val PHONE = Regex("^\\+?[\\d\\u06F0-\\u06F9\\u0660-\\u0669][\\d\\u06F0-\\u06F9\\u0660-\\u0669 ()-]{5,18}$")
    }
}
