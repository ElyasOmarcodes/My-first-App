package com.elyas.multiling

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout

/** DEBUG ONLY: a full-screen text field that opens the keyboard at once, for
 *  CI screenshots of the keyboard (portrait and landscape). */
class KeyboardTestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("land", false)) {
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        // CI shots of one layout: make it the only keyboard language
        intent.getStringExtra("lang")?.let { code ->
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                .edit().putStringSet("languages", setOf(code)).commit()
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF3A6B4A.toInt())
        val et = EditText(this)
        et.hint = "Keyflux"
        et.setBackgroundColor(0xFFFFFFFF.toInt())
        root.addView(et, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        // CI: a text to delete, or a sign-in form
        intent.getStringExtra("text")?.let { et.setText(it.replace('_', ' ')); et.setSelection(et.text.length) }
        if (intent.getBooleanExtra("login", false)) {
            et.hint = "E-mail"
            et.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            et.setAutofillHints(android.view.View.AUTOFILL_HINT_USERNAME)
            val pw = EditText(this)
            pw.hint = "Password"
            pw.setBackgroundColor(0xFFFFFFFF.toInt())
            pw.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            pw.setAutofillHints(android.view.View.AUTOFILL_HINT_PASSWORD)
            root.addView(pw, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { topMargin = 300 })
        }
        setContentView(root)
        et.requestFocus()
    }
}
