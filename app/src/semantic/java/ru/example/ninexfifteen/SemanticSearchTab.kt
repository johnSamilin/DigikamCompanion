package ru.example.ninexfifteen

import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.work.WorkManager

internal fun semanticSearchTab(
    activity: FilterActivity,
    libraryKey: String?,
    initialText: String,
    referenceTitle: String?,
    onTextChanged: (String) -> Unit,
): View {
    val input = EditText(activity).apply {
        hint = "e.g. mountains at sunset"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        filters = arrayOf(InputFilter.LengthFilter(500))
        setSingleLine(true)
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setText(initialText)
        setSelection(text.length)
        PunkStyle.input(this)
        setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            activity.finish()
            true
        }
    }
    val reference = TextView(activity).apply {
        text = referenceTitle
        isVisible = referenceTitle != null
        PunkStyle.title(this)
    }
    val clearSearch = Button(activity).apply {
        text = "Clear search"
        isVisible = initialText.isNotBlank() || referenceTitle != null
        PunkStyle.button(this, primary = false)
        setOnClickListener { input.setText("") }
    }
    input.doAfterTextChanged { editable ->
        val text = editable?.toString().orEmpty()
        reference.isVisible = false
        clearSearch.isVisible = text.isNotBlank()
        onTextChanged(text)
    }
    val status = TextView(activity).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        PunkStyle.label(this)
    }
    val updateIndex = Button(activity).apply {
        text = "Update index"
        isEnabled = false
        PunkStyle.button(this, primary = false)
        setOnClickListener {
            isEnabled = false
            status.text = "Index update queued."
            SemanticIndexWorker.requestUpdate(activity)
        }
    }
    if (libraryKey == null) {
        status.text = "Load a digiKam library to update the index."
    } else {
        status.text = "Checking the local index…"
        val revision = SemanticIndex.revision(activity.applicationContext)
        WorkManager.getInstance(activity).getWorkInfosForUniqueWorkLiveData(SEMANTIC_SCAN_WORK).observe(activity) { infos ->
            val work = latestIndexWork(infos.orEmpty())
            updateIndex.isEnabled = work?.state?.isFinished != false
            status.text = indexStatus(work, libraryKey, revision)
        }
    }
    val padding = (16 * activity.resources.displayMetrics.density).toInt()
    return ScrollView(activity).apply {
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, padding)
            addView(TextView(activity).apply {
                text = "Search by objects, scenes or descriptions. English queries work best."
                setPadding(0, 0, 0, padding)
                PunkStyle.label(this)
            })
            addView(reference)
            addView(input, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(clearSearch)
            addView(Button(activity).apply {
                text = "Show results"
                PunkStyle.button(this)
                setOnClickListener { activity.finish() }
            })
            addView(status)
            addView(updateIndex)
        })
    }
}
