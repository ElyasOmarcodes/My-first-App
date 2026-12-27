package com.elyas.multiling

/**
 * A single key definition. For normal character keys [code] is 0 and [label]
 * is committed as text. Special keys use negative [code] values from [Keys].
 */
data class KeyDef(
    val label: String,
    val shifted: String? = null,
    val alternates: List<String> = emptyList(),
    val code: Int = 0,
    val width: Float = 1f,
    val hint: String? = null,
    /** drawn icon in the hint corner instead of text (Keys.ICON_*) */
    val hintIcon: Int = 0,
    val repeatable: Boolean = false,
    /** drawn on the key; with a non-empty [label] the label is its caption */
    val icon: Int = 0,
    /** which part of the look paints it (Keys.ROLE_*) */
    val role: Int = 0
) {
    /** All long-press candidates: shifted char first, then extra alternates. */
    fun popupChars(shiftActive: Boolean): List<String> {
        val list = ArrayList<String>()
        if (shiftActive) {
            if (code == 0) list.add(label)
        } else {
            shifted?.let { list.add(it) }
        }
        list.addAll(alternates)
        return list.distinct()
    }
}

object Keys {
    const val SHIFT = -1
    const val DELETE = -2
    const val SYM = -3       // go to symbols page 1
    const val ABC = -4       // back to letters
    const val SYM2 = -5      // symbols page 2
    const val ENTER = -6
    const val SPACE = -7
    const val MIC = -8
    const val ARROW_UP = -10
    const val ARROW_DOWN = -11
    const val ARROW_LEFT = -12
    const val ARROW_RIGHT = -13

    // pages
    const val MENU = -20
    const val EDIT_PANEL = -21
    const val NUMPAD = -22
    const val EMOJI = -23
    const val SETTINGS = -24
    const val LANGS = -25
    const val CLIPBOARD = -26
    const val KAOMOJI = -27
    const val SPLIT = -28    // toggle split keyboard (tablets/foldables)
    const val RESIZE = -29   // toggle live keyboard-height resize mode
    const val HIDE = -30     // close the keyboard
    const val LANG_CYCLE = -31 // step to the next keyboard language in place

    // key roles: 0 decides from the code
    const val ROLE_LETTER = 1
    const val ROLE_FUNCTION = 2
    const val ROLE_ACTION = 3

    // drawn icons (KeyDef.hintIcon)
    const val ICON_MIC = 1

    // edit-panel actions
    const val ESC = -42   // (was -30, which collided with HIDE)
    const val TAB = -43   // (was -31, which collided with LANG_CYCLE and drew a globe)
    const val COPY = -32
    const val CUT = -33
    const val PASTE = -34
    const val SELECT_ALL = -35
    const val FWD_DEL = -36
    const val HOME = -37
    const val END = -38
    const val UNDO = -40
    const val REDO = -41

    // one-handed keyboard, against the left or right edge
    const val HAND_LEFT = -50
    const val HAND_RIGHT = -51
}

/** One language with its letter rows. Rows are defined visually left-to-right. */
data class Language(
    val code: String,
    val nativeName: String,
    val rows: List<List<KeyDef>>,
    val digits: String,
    val rtl: Boolean,
    /** period key label and its long-press alternates */
    val period: String = ".",
    val periodAlts: List<String> = listOf("،", "؟", "!", ":", "؛", "…"),
    /** the key shown between 123 and space */
    val extraKey: KeyDef = KeyDef("ـ", null, listOf("ٓ", "ٰ", "ٔ"))
)
