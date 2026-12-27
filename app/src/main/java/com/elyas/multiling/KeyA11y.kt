package com.elyas.multiling

import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.customview.widget.ExploreByTouchHelper

/**
 * The keys as a screen reader (TalkBack) sees them. The keyboard is one
 * drawing; this gives every key in it a name, a place and its actions, so a
 * finger moving over the keys hears them.
 *
 * Whether a key is typed on lifting the finger or on a double tap is the
 * person's choice in TalkBack: it recognises these as keys of a keyboard.
 */
class KeyA11y(private val kv: KeyboardView) : ExploreByTouchHelper(kv) {

    override fun getVirtualViewAt(x: Float, y: Float): Int = kv.keyIndexAt(x, y).let { if (it < 0) INVALID_ID else it }

    override fun getVisibleVirtualViews(ids: MutableList<Int>) { for (i in 0 until kv.keyCount) ids.add(i) }

    override fun onPopulateEventForVirtualView(id: Int, event: AccessibilityEvent) {
        event.contentDescription = kv.keyName(id)
    }

    @Suppress("DEPRECATION")
    override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
        node.className = "android.inputmethodservice.Keyboard\$Key"
        node.contentDescription = kv.keyName(id)
        val r = Rect()
        // a key that has just gone still needs some place
        if (!kv.keyBounds(id, r) || r.isEmpty) r.set(0, 0, 1, 1)
        node.setBoundsInParent(r)
        node.isTextEntryKey = true
        node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
        kv.holdName(id)?.let {
            node.isLongClickable = true
            node.addAction(AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK, it))
        }
    }

    override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfoCompat.ACTION_CLICK -> {
            sendEventForVirtualView(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
            kv.pressKey(id)
        }
        AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> kv.holdKey(id)
        else -> false
    }
}
