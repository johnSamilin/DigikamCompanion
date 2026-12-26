package ru.example.ninexfifteen

import android.app.Activity
import android.app.AlertDialog
import android.widget.Button
import android.widget.LinearLayout
import ru.example.ninexfifteen.TagDialogs.setSaving

internal object PhotoFaceEditor {
    fun open(
        activity: Activity,
        path: String,
        faces: DigikamLibrary.FaceSelection,
        region: FaceRegion,
        previous: FaceMark?,
        onClosed: (changed: Boolean) -> Unit,
    ) {
        var tags = faces.tags
        var selected = previous?.tagId?.takeIf { id ->
            id !in faces.specialTagIds && TagTree(tags).rows.any { it.tag.id == id }
        }
        var changed = false
        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (previous?.confirmed == true) "Edit face mark" else "Tag face")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .apply { if (previous != null) setNeutralButton("Remove mark", null) }
            .create()
        val picker = TagPickerView(activity, tags, multiple = false, { it == selected }, onClick = { id, _ ->
            selected = id
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
        }, excluded = faces.specialTagIds)
        val newTag = Button(activity).apply {
            text = "New tag"
            PunkStyle.button(this)
            setOnClickListener {
                TagDialogs.edit(activity, tags) { tag ->
                    changed = true
                    tags = (tags + tag).sortedBy { it.name }
                    selected = tag.id
                    picker.updateTags(tags, revealTagId = tag.id)
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                }
            }
        }
        dialog.setView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(newTag)
            addView(picker)
        })
        TagDialogs.showPicker(dialog)
        dialog.setOnDismissListener { onClosed(changed) }

        fun save(tagId: Long?) {
            dialog.setSaving(true)
            picker.setEditingEnabled(false)
            newTag.isEnabled = false
            TagDialogs.run(activity, { updateFace(path, region, previous, tagId) }) { result ->
                result.onSuccess {
                    changed = true
                    dialog.dismiss()
                }.onFailure {
                    dialog.setSaving(false)
                    picker.setEditingEnabled(true)
                    newTag.isEnabled = true
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = selected != null
                    TagDialogs.showError(activity, "Unable to save face mark", it)
                }
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            isEnabled = selected != null
            setOnClickListener { selected?.let(::save) }
        }
        if (previous != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(null) }
    }
}
