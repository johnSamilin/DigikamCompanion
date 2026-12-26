package ru.example.ninexfifteen

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged

internal object TagDialogs {
    fun edit(activity: Activity, tags: List<DigikamLibrary.Tag>, tag: DigikamLibrary.Tag? = null, onSaved: (DigikamLibrary.Tag) -> Unit) {
        val tree = TagTree(tags)
        val parents = tree.parentChoices(tag?.id)
        val parentOptions = listOf("Top level") + parents.map { tree.path(it.tag) }
        val name = EditText(activity).apply {
            hint = "Tag name"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
            setText(tag?.name.orEmpty())
            setSelection(length())
        }
        val parent = Spinner(activity).apply {
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, parentOptions).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(parents.indexOfFirst { it.tag.id == tag?.parentId } + 1)
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, 0, padding, padding / 2)
            addView(name)
            addView(TextView(activity).apply { text = "Parent tag" })
            addView(parent)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (tag == null) "New tag" else "Edit tag")
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val newName = name.text.toString()
            val parentId = parents.getOrNull(parent.selectedItemPosition - 1)?.tag?.id ?: 0L
            try {
                tree.validateEdit(tag?.id, parentId, newName)
            } catch (error: IllegalArgumentException) {
                name.error = error.message
                return@setOnClickListener
            }
            dialog.setSaving(true)
            name.isEnabled = false
            parent.isEnabled = false
            run(activity, { saveTag(tag?.id, parentId, newName) }) { result ->
                result.onSuccess {
                    dialog.dismiss()
                    onSaved(it)
                }.onFailure {
                    dialog.setSaving(false)
                    name.isEnabled = true
                    parent.isEnabled = true
                    name.error = it.message ?: "Unable to save tag"
                }
            }
        }
    }

    fun <T> run(activity: Activity, work: DigikamLibrary.() -> T, complete: (Result<T>) -> Unit) {
        val library = DigikamLibrary(activity.applicationContext)
        Thread {
            val result = runCatching { library.work() }
            activity.runOnUiThread {
                if (!activity.isFinishing && !activity.isDestroyed) complete(result)
            }
        }.start()
    }

    fun showError(activity: Activity, message: String, error: Throwable) {
        Toast.makeText(activity, "$message: ${error.message}", Toast.LENGTH_LONG).show()
    }

    fun AlertDialog.setSaving(saving: Boolean) {
        setCancelable(!saving)
        setCanceledOnTouchOutside(!saving)
        getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = !saving
        getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled = !saving
        getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = !saving
    }

    fun showPicker(dialog: AlertDialog) {
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }
}

internal class TagPickerView(
    activity: Activity,
    tags: List<DigikamLibrary.Tag>,
    private val multiple: Boolean,
    private val isSelected: (Long) -> Boolean,
    private val onClick: (Long, Boolean) -> Unit,
    private val excluded: Set<Long> = emptySet(),
) : LinearLayout(activity) {
    private val search = EditText(activity).apply {
        hint = "Search tags"
        setSingleLine()
        PunkStyle.input(this)
    }
    private val list = ListView(activity).apply {
        choiceMode = if (multiple) ListView.CHOICE_MODE_MULTIPLE else ListView.CHOICE_MODE_SINGLE
    }
    private var choices = emptyList<Pair<Long, String>>()
    private var filtered = emptyList<Pair<Long, String>>()

    init {
        orientation = VERTICAL
        isFocusableInTouchMode = true
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val height = minOf((320 * resources.displayMetrics.density).toInt(), resources.displayMetrics.heightPixels / 3)
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, height))
        list.setOnItemClickListener { _, _, position, _ -> onClick(filtered[position].first, list.isItemChecked(position)) }
        search.doAfterTextChanged { refreshList() }
        updateTags(tags)
        requestFocus()
    }

    fun setEditingEnabled(enabled: Boolean) {
        search.isEnabled = enabled
        list.isEnabled = enabled
    }

    fun updateTags(tags: List<DigikamLibrary.Tag>, revealTagId: Long? = null) {
        val tree = TagTree(tags)
        choices = tree.rows.filter { it.tag.id !in excluded }.map { it.tag.id to tree.path(it.tag) }
        refreshList()
        if (revealTagId != null) {
            if (filtered.none { it.first == revealTagId }) search.text.clear()
            list.setSelection(filtered.indexOfFirst { it.first == revealTagId })
        }
    }

    private fun refreshList() {
        val query = search.text.toString().trim()
        filtered = choices.filter { (_, path) -> path.contains(query, ignoreCase = true) }
        val layout = if (multiple) android.R.layout.simple_list_item_multiple_choice else android.R.layout.simple_list_item_single_choice
        list.adapter = ArrayAdapter(context, layout, filtered.map { it.second })
        list.clearChoices()
        filtered.forEachIndexed { index, (id) -> if (isSelected(id)) list.setItemChecked(index, true) }
    }
}
