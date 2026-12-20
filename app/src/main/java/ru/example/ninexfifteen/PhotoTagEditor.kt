package ru.example.ninexfifteen

import android.app.Activity
import android.app.AlertDialog
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.widget.Toast

internal object PhotoTagEditor {
    fun open(activity: Activity, paths: List<String>, onSaved: () -> Unit) {
        if (paths.isEmpty()) return
        Thread {
            val result = runCatching { DigikamLibrary(activity).loadPhotoTags(paths) }
            activity.runOnUiThread {
                result.onSuccess { selection -> showDialog(activity, paths, selection, onSaved) }
                    .onFailure { showError(activity, "Unable to load tags", it) }
            }
        }.start()
    }

    private fun showDialog(
        activity: Activity,
        paths: List<String>,
        selection: DigikamLibrary.PhotoTagSelection,
        onSaved: () -> Unit,
    ) {
        val rows = TagTree(selection.tags).rows
        val visibleIds = rows.mapTo(mutableSetOf()) { it.tag.id }
        val common = PhotoTags.common(selection.tagsByPhoto).intersect(visibleIds)
        val selected = common.toMutableSet()
        val names = rows.map { (tag, depth) ->
            SpannableString(tag.name).apply {
                if (depth > 0 && isNotEmpty()) {
                    val indent = LeadingMarginSpan.Standard(PunkStyle.tagIndent(activity, depth))
                    setSpan(indent, 0, length, Spanned.SPAN_PARAGRAPH)
                }
            }
        }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle(if (paths.size == 1) "Photo tags" else "Common tags (${paths.size} photos) · Other tags kept")
            .setMultiChoiceItems(names, BooleanArray(rows.size) { rows[it].tag.id in common }) { _, index, checked ->
                val id = rows[index].tag.id
                if (checked) selected.add(id) else selected.remove(id)
            }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val changes = PhotoTags.changes(common, selected)
                if (changes.added.isEmpty() && changes.removed.isEmpty()) return@setPositiveButton
                Thread {
                    val result = runCatching { DigikamLibrary(activity).updatePhotoTags(paths, changes) }
                    activity.runOnUiThread {
                        result.onSuccess { onSaved() }
                            .onFailure { showError(activity, "Unable to save tags", it) }
                    }
                }.start()
            }
            .show()
    }

    private fun showError(activity: Activity, message: String, error: Throwable) {
        Toast.makeText(activity, "$message: ${error.message}", Toast.LENGTH_LONG).show()
    }
}
