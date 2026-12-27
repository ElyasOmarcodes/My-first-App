package com.elyas.multiling

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import androidx.preference.PreferenceManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.skydoves.colorpickerview.ActionMode
import com.skydoves.colorpickerview.ColorEnvelope
import com.skydoves.colorpickerview.ColorPickerView
import com.skydoves.colorpickerview.listeners.ColorEnvelopeListener
import com.skydoves.colorpickerview.sliders.AlphaSlideBar
import com.skydoves.colorpickerview.sliders.BrightnessSlideBar

/**
 * The full colour picker: a colour wheel with brightness (and, where it
 * means something, transparency) sliders, a hex field, and the last colours
 * used. The change shows live behind the sheet through [onLive]; closing the
 * sheet without "use" gives the old colour back.
 */
object ColorSheet {
    private const val RECENT = "color_recent"

    private fun recent(c: Context): List<Int> =
        PreferenceManager.getDefaultSharedPreferences(c).getString(RECENT, "").orEmpty()
            .split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }

    private fun remember(c: Context, color: Int) {
        val l = (listOf(color) + recent(c).filter { it != color }).take(8)
        PreferenceManager.getDefaultSharedPreferences(c).edit()
            .putString(RECENT, l.joinToString(",") { "%08X".format(it) }).apply()
    }

    fun hex(color: Int, alpha: Boolean): String =
        if (alpha && color ushr 24 != 0xFF) "#%08X".format(color) else "#%06X".format(color and 0xFFFFFF)

    fun parse(s: String, alpha: Boolean): Int? {
        val t = s.trim().removePrefix("#")
        if (t.length != 6 && !(alpha && t.length == 8)) return null
        val v = t.toLongOrNull(16)?.toInt() ?: return null
        return if (t.length == 6) v or (0xFF shl 24) else v
    }

    @SuppressLint("SetTextI18n")
    fun show(
        c: Context, title: CharSequence, start: Int, alpha: Boolean,
        onLive: ((Int) -> Unit)? = null, onCancel: () -> Unit = {}, onDone: (Int) -> Unit
    ): BottomSheetDialog {
        val dp = { v: Float -> Ui.dp(c, v) }
        val first = if (alpha) start else start or (0xFF shl 24)
        var picked = first
        var done = false

        val sheet = BottomSheetDialog(c)
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(20f), dp(22f), dp(18f))
        }

        // ---- title, and the old colour beside the new
        val head = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(c).apply {
            TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Hk_CardTitle)
            text = title
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val pair = PairPatch(c, first)
        head.addView(pair, LinearLayout.LayoutParams(dp(92f), dp(40f)).apply { marginStart = dp(12f) })
        root.addView(head)

        // ---- wheel and sliders (com.github.skydoves:colorpickerview)
        val brightness = BrightnessSlideBar(c, null)
        val opacity = if (alpha) AlphaSlideBar(c, null) else null
        // the one-argument constructor leaves the view half made
        val wheel = ColorPickerView(c, null)
        val field = EditText(c)
        var quiet = false          // a change made by code, not by the user

        fun put(color: Int, fromField: Boolean = false) {
            picked = if (alpha) color else color or (0xFF shl 24)
            pair.now = picked
            if (!fromField) {
                quiet = true
                field.setText(hex(picked, alpha)); field.setSelection(field.text.length)
                quiet = false
            }
            onLive?.invoke(picked)
        }
        var painted = false
        fun aim(color: Int) = wheel.post {
            // the wheel is a bitmap of the view's size, so it waits for one
            if (wheel.width == 0) return@post
            if (!painted) { painted = true; wheel.setHsvPaletteDrawable() }
            try { wheel.selectByHsvColor(color) } catch (_: Exception) {}
            // the library lets sliders settle on their own; ours is the truth
            pair.now = picked
        }

        wheel.actionMode = ActionMode.ALWAYS
        wheel.attachBrightnessSlider(brightness)
        opacity?.let { wheel.attachAlphaSlider(it) }
        wheel.setColorListener(object : ColorEnvelopeListener {
            override fun onColorSelected(e: ColorEnvelope, fromUser: Boolean) { if (fromUser) put(e.color) }
        })
        root.addView(wheel, LinearLayout.LayoutParams(dp(208f), dp(208f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(14f)
        })
        for (s in listOfNotNull<View>(brightness, opacity)) {
            (s as? BrightnessSlideBar)?.apply { setBorderSize(0) }
            (s as? AlphaSlideBar)?.apply { setBorderSize(0) }
            val frame = Rounded(c).apply { addView(s, FrameLayout.LayoutParams(-1, -1)) }
            root.addView(frame, LinearLayout.LayoutParams(-1, dp(26f)).apply { topMargin = dp(16f) })
        }

        // ---- hex and the latest colours
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        field.apply {
            setSingleLine()
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_LTR
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 15f
            filters = arrayOf(InputFilter.LengthFilter(9))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            contentDescription = c.getString(R.string.color_hex)
            setTextColor(Ui.attr(c, com.google.android.material.R.attr.colorOnSurface))
            background = KbChrome.flat(Ui.attr(c, com.google.android.material.R.attr.colorSurfaceContainerHighest), dp(14f).toFloat())
            setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    if (quiet) return
                    val v = parse(s.toString(), alpha) ?: return
                    put(v, true); aim(v)
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            })
        }
        row.addView(field, LinearLayout.LayoutParams(dp(124f), -2))
        val old = recent(c).take(6)
        if (old.isNotEmpty()) row.addView(SwatchGrid(c, old.toIntArray(), 34f, custom = false, round = true) { v ->
            put(v); aim(v)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12f) })
        root.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f) })

        // ---- buttons
        val btns = LinearLayout(c)
        val cancel = MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        cancel.setText(android.R.string.cancel)
        cancel.setOnClickListener { sheet.dismiss() }
        val ok = MaterialButton(c)
        ok.setText(R.string.color_use)
        ok.setOnClickListener { done = true; remember(c, picked); sheet.dismiss(); onDone(picked) }
        btns.addView(cancel, LinearLayout.LayoutParams(0, dp(52f), 1f).apply { marginEnd = dp(10f) })
        btns.addView(ok, LinearLayout.LayoutParams(0, dp(52f), 1.6f))
        root.addView(btns, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14f) })

        sheet.setContentView(root)
        sheet.behavior.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
            // a drag inside the wheel must not pull the sheet down
            isDraggable = false
        }
        // with a live preview behind it the screen stays bright
        if (onLive != null) sheet.window?.setDimAmount(0.06f)
        sheet.setOnDismissListener { if (!done) onCancel() }
        put(first)
        sheet.setOnShowListener { aim(first) }
        sheet.show()
        return sheet
    }

    /** Old and new side by side, on a chequered ground for transparency. */
    @SuppressLint("ViewConstructor")
    private class PairPatch(c: Context, private val was: Int) : View(c) {
        var now: Int = was
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val clip = android.graphics.Path()

        override fun onDraw(cv: Canvas) {
            val r = height * 0.36f
            clip.rewind(); clip.addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), r, r, android.graphics.Path.Direction.CW)
            cv.save(); cv.clipPath(clip)
            val s = height / 5f
            for (i in 0..(width / s).toInt()) for (j in 0..5) {
                p.color = if ((i + j) % 2 == 0) Color.WHITE else 0xFFD5D7DE.toInt()
                cv.drawRect(i * s, j * s, (i + 1) * s, (j + 1) * s, p)
            }
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val half = width * 0.38f
            p.color = was
            if (rtl) cv.drawRect(width - half, 0f, width.toFloat(), height.toFloat(), p) else cv.drawRect(0f, 0f, half, height.toFloat(), p)
            p.color = now
            if (rtl) cv.drawRect(0f, 0f, width - half, height.toFloat(), p) else cv.drawRect(half, 0f, width.toFloat(), height.toFloat(), p)
            cv.restore()
        }
    }

    /** Clips the library's square bars to a capsule. */
    private class Rounded(c: Context) : FrameLayout(c) {
        init {
            layoutDirection = LAYOUT_DIRECTION_LTR
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, v.height / 2f)
            }
        }
    }
}
