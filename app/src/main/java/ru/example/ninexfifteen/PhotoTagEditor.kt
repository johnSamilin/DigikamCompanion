package ru.example.ninexfifteen

import android.app.Activity
import android.app.AlertDialog
import ru.example.ninexfifteen.TagDialogs.setSaving

internal object PhotoTagEditor {
    fun open(activity: Activity, paths: List<String>, onSaved: () -> Unit) {
        if (paths.isEmpty()) return
        TagDialogs.run(activity, { loadPhotoTags(paths) }) { result ->
            result.onSuccess { selection -> showDialog(activity, paths, selection, onSaved) }
                .onFailure { TagDialogs.showError(activity, "Unable to load tags", it) }
        }
    }

    private fun showDialog(
        activity: Activity,
        paths: List<String>,
        selection: DigikamLibrary.PhotoTagSelection,
        onSaved: () -> Unit,
    ) {
        var tags = selection.tags
        val common = PhotoTags.common(selection.tagsByPhoto) - TagTree(tags).systemTagIds
        val selected = common.toMutableSet()
        val picker = TagPickerView(activity, tags, multiple = true, selected::contains, onClick = { id, checked ->
            if (checked) selected.add(id) else selected.remove(id)
        })
        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (paths.size == 1) "Photo tags" else "Common tags (${paths.size} photos) · Other tags kept")
            .setView(picker)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("New tag", null)
            .setPositiveButton("Save", null)
            .create()
        TagDialogs.showPicker(dialog)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            TagDialogs.edit(activity, tags) { tag ->
                tags = (tags + tag).sortedBy { it.name }
                selected.add(tag.id)
                picker.updateTags(tags, revealTagId = tag.id)
                onSaved()
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val changes = PhotoTags.changes(common, selected)
            if (changes.added.isEmpty() && changes.removed.isEmpty()) {
                dialog.dismiss()
                return@setOnClickListener
            }
            dialog.setSaving(true)
            picker.setEditingEnabled(false)
            TagDialogs.run(activity, { updatePhotoTags(paths, changes) }) { result ->
                result.onSuccess {
                    dialog.dismiss()
                    onSaved()
                }.onFailure {
                    dialog.setSaving(false)
                    picker.setEditingEnabled(true)
                    TagDialogs.showError(activity, "Unable to save tags", it)
                }
            }
        }
    }
}
