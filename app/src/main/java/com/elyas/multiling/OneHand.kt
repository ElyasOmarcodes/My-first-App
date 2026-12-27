package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/**
 * The keyboard drawn narrower against one edge of the screen, within reach
 * of one thumb. The strip left over holds two buttons: move to the other
 * side, and back to full width.
 */
@SuppressLint("ViewConstructor")
class OneHandFrame(c: Context, private val board: View,
                   private val onFlip: () -> Unit, private val onFull: () -> Unit) : FrameLayout(c) {

    companion object {
        const val PREF = "one_hand"
        const val PREF_WIDTH = "one_hand_width"
        const val OFF = "off"
        const val LEFT = "left"
        const val RIGHT = "right"
        const val WIDTH = 82
        private const val GLIDE_MS = 340L
    }

    private val side = LinearLayout(c)
    private val flip = ImageView(c)
    private val full = ImageView(c)

    /** Which edge the keyboard leans on; [OFF] is the full width. */
    var at = OFF
        private set
    private var percent = WIDTH

    init {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        addView(board, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        side.orientation = LinearLayout.VERTICAL
        side.gravity = Gravity.CENTER
        val s = KbChrome.dp(c, 48f)
        for ((v, name) in listOf(full to R.string.one_hand_full, flip to R.string.one_hand_flip)) {
            v.scaleType = ImageView.ScaleType.CENTER
            v.contentDescription = c.getString(name)
            side.addView(v, LinearLayout.LayoutParams(s, s).apply { topMargin = s / 6; bottomMargin = s / 6 })
        }
        full.setOnClickListener { onFull() }
        flip.setOnClickListener { onFlip() }
        side.visibility = View.GONE
        addView(side, LayoutParams(0, LayoutParams.MATCH_PARENT))
    }

    /** The keyboard glides from where it was to its new place. */
    private fun glide() {
        if (!isLaidOut || board.width == 0) return
        val from = board.x
        val fromW = board.width
        val v = viewTreeObserver
        v.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                (if (v.isAlive) v else viewTreeObserver).removeOnPreDrawListener(this)
                if (board.width == 0) return true
                val ease = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
                board.animate().cancel()
                board.pivotX = 0f
                board.scaleX = fromW.toFloat() / board.width
                board.translationX = from - board.left
                board.animate().translationX(0f).scaleX(1f).setDuration(GLIDE_MS).setInterpolator(ease)
                    .withLayer().start()
                if (at != OFF) {
                    // the buttons come in from the edge the keyboard left
                    side.animate().cancel()
                    side.alpha = 0f
                    side.translationX = (if (at == RIGHT) -0.5f else 0.5f) * side.width
                    side.animate().alpha(1f).translationX(0f).setStartDelay(GLIDE_MS / 4)
                        .setDuration(GLIDE_MS * 3 / 4).setInterpolator(ease).start()
                }
                return true
            }
        })
    }

    fun set(where: String, widthPercent: Int, look: KbLook) {
        if (where != at) glide()
        at = where
        percent = widthPercent.coerceIn(65, 95)
        setBackgroundColor(look.bg)
        side.visibility = if (where == OFF) View.GONE else View.VISIBLE
        if (where != OFF) {
            val r = KbChrome.dp(context, 24f).toFloat()
            full.setImageDrawable(KbChrome.icon(context, R.drawable.ic_key_expand, look.fnText))
            flip.setImageDrawable(KbChrome.icon(context,
                if (where == LEFT) R.drawable.ic_key_arrow_right else R.drawable.ic_key_arrow_left, look.fnText))
            for (v in listOf(full, flip)) v.background = KbChrome.ripple(KbChrome.shape(look.fn, r), look.fnText, r)
        }
        requestLayout()
    }

    fun boardWidth(all: Int): Int = if (at == OFF) all else all * percent / 100

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val all = MeasureSpec.getSize(widthMeasureSpec)
        val w = boardWidth(all)
        (board.layoutParams as LayoutParams).apply {
            width = if (at == OFF) LayoutParams.MATCH_PARENT else w
            gravity = Gravity.TOP or (if (at == RIGHT) Gravity.RIGHT else Gravity.LEFT)
        }
        (side.layoutParams as LayoutParams).apply {
            width = all - w
            gravity = if (at == RIGHT) Gravity.LEFT else Gravity.RIGHT
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        // as tall as the keyboard turned out, so the buttons sit in the middle
        if (at != OFF) side.measure(MeasureSpec.makeMeasureSpec(all - w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY))
    }
}
