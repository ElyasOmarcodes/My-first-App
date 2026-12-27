package com.elyas.multiling

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.autofill.inline.v1.InlineSuggestionUi

/** DEBUG ONLY: a stand-in password manager with two made-up accounts, so CI
 *  can see saved passwords arrive in the keyboard's strip. */
@RequiresApi(30)
class TestFillService : AutofillService() {
    @android.annotation.SuppressLint("RestrictedApi")
    override fun onFillRequest(request: FillRequest, cancel: CancellationSignal, callback: FillCallback) {
        val ids = HashMap<String, AutofillId>()
        fun walk(n: AssistStructure.ViewNode) {
            n.autofillHints?.forEach { h -> n.autofillId?.let { ids[h] = it } }
            for (i in 0 until n.childCount) walk(n.getChildAt(i))
        }
        val s = request.fillContexts.last().structure
        for (i in 0 until s.windowNodeCount) walk(s.getWindowNodeAt(i).rootViewNode)
        val user = ids[View.AUTOFILL_HINT_USERNAME]; val pass = ids[View.AUTOFILL_HINT_PASSWORD]
        val inline = request.inlineSuggestionsRequest
        android.util.Log.i("TestFill", "fields ${ids.keys}, keyboard asks for chips: ${inline != null}")
        if (user == null || pass == null) { callback.onSuccess(null); return }
        val tap = PendingIntent.getActivity(this, 0, Intent(this, KeyboardTestActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val r = FillResponse.Builder()
        for ((name, word) in listOf("ali.khan@example.com" to "test-one", "sara@example.org" to "test-two")) {
            val menu = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply { setTextViewText(android.R.id.text1, name) }
            val d = Dataset.Builder(menu)
            inline?.inlinePresentationSpecs?.lastOrNull()?.let { spec ->
                val slice = InlineSuggestionUi.newContentBuilder(tap).setTitle(name).setSubtitle("••••").build().slice
                d.setInlinePresentation(InlinePresentation(slice, spec, false))
            }
            d.setValue(user, AutofillValue.forText(name))
            d.setValue(pass, AutofillValue.forText(word))
            r.addDataset(d.build())
        }
        callback.onSuccess(r.build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()
}
