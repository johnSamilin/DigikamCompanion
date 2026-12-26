package ru.example.ninexfifteen

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.ShapeDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout

class FilterActivity : FragmentActivity() {
    private lateinit var tagsView: RecyclerView
    private lateinit var albumsView: RecyclerView
    private lateinit var statusView: TextView
    private lateinit var tabs: TabLayout
    private var tagActions: LinearLayout? = null
    private var tags = emptyList<DigikamLibrary.Tag>()
    private var filtersLoaded = false
    private var searchDraft: String? = null
    private var selectedTagIds = mutableSetOf<Long>()
    private var selectedAlbumIds = mutableSetOf<Long>()
    private var childrenById = emptyMap<Long?, List<DigikamLibrary.Tag>>()
    private var childrenByAlbumId = emptyMap<Long?, List<DigikamLibrary.Album>>()
    private var tagAdapter: TagAdapter? = null
    private var albumAdapter: AlbumAdapter? = null
    private val searchHandler = Handler(Looper.getMainLooper())
    private val wallpaperTagsMode get() = intent.getBooleanExtra(EXTRA_WALLPAPER_TAGS_MODE, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedTagIds = (if (wallpaperTagsMode) {
            AppSettings.wallpaperRotationTagIds(this)
        } else {
            AppSettings.selectedTagIds(this)
        }).toMutableSet()
        selectedAlbumIds = AppSettings.selectedAlbumIds(this).toMutableSet()
        searchDraft = savedInstanceState?.getString(SEARCH_DRAFT)
        if (searchDraft != null) returnSearchDraft()

        tagsView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@FilterActivity)
        }
        albumsView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@FilterActivity)
        }
        statusView = TextView(this).apply {
            gravity = Gravity.CENTER
            text = "Loading tags..."
            PunkStyle.label(this)
        }
        tabs = TabLayout(this).apply {
            setBackgroundColor(Color.WHITE)
            setSelectedTabIndicatorColor(Color.rgb(26, 26, 26))
            setSelectedTabIndicatorHeight((3 * resources.displayMetrics.density).toInt())
        }
        val panels = buildList {
            tabs.addFilterTab(if (wallpaperTagsMode) "Tags for wallpapers" else "Tags")
            add(searchContainer("Search tags", tagsView, if (wallpaperTagsMode) null else createTagActions()) { query ->
                tagAdapter?.updateQuery(query)?.let(tagsView::scrollToPosition)
            })
            if (!wallpaperTagsMode) {
                tabs.addFilterTab("Albums")
                add(searchContainer("Search albums", albumsView) { query ->
                    albumAdapter?.updateQuery(query)?.let(albumsView::scrollToPosition)
                })
                SearchEdition.createSearchTab(
                    this@FilterActivity,
                    intent.getStringExtra(EXTRA_LIBRARY_KEY),
                    searchDraft ?: intent.getStringExtra(EXTRA_SEARCH_TEXT).orEmpty(),
                    intent.getStringExtra(EXTRA_SEARCH_REFERENCE).takeIf { searchDraft == null },
                ) { text ->
                    searchDraft = text
                    returnSearchDraft()
                    updateTabHighlights()
                }?.let { panel ->
                    tabs.addFilterTab("Search")
                    add(panel)
                }
            }
        }
        val content = FrameLayout(this).apply {
            isFocusableInTouchMode = true
            panels.forEach { addView(it, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT) }
            addView(statusView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        fun showTab(position: Int) {
            panels.forEachIndexed { index, panel ->
                panel.visibility = if (index == position) View.VISIBLE else View.GONE
            }
            updateFilterStatus()
        }
        val initialTab = savedInstanceState?.getInt(SELECTED_TAB)
            ?: if (intent.getBooleanExtra(EXTRA_SHOW_SEARCH, false)) SEARCH_TAB else TAGS_TAB
        tabs.getTabAt(initialTab)?.select()
        showTab(tabs.selectedTabPosition)
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                content.requestFocus()
                WindowCompat.getInsetsController(window, content).hide(WindowInsetsCompat.Type.ime())
                showTab(tab.position)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            PunkStyle.screen(this)
            addView(tabs)
            addView(
                content,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        })
        content.requestFocus()
        updateTabHighlights()
        loadTags()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(SELECTED_TAB, tabs.selectedTabPosition)
        outState.putString(SEARCH_DRAFT, searchDraft)
    }

    private fun returnSearchDraft() {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_SEARCH_TEXT, searchDraft.orEmpty().trim()))
    }

    private fun TabLayout.addFilterTab(title: String) {
        val label = TextView(context).apply {
            text = title
            isAllCaps = true
            gravity = Gravity.CENTER
            val padding = (8 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            PunkStyle.title(this)
        }
        addTab(newTab().setText(title).setCustomView(label))
    }

    private fun updateTabHighlights() {
        markTab(TAGS_TAB, selectedTagIds.isNotEmpty())
        markTab(ALBUMS_TAB, selectedAlbumIds.isNotEmpty())
        val hasSearch = searchDraft?.isNotBlank() ?: (
            !intent.getStringExtra(EXTRA_SEARCH_TEXT).isNullOrBlank() || intent.hasExtra(EXTRA_SEARCH_REFERENCE)
        )
        markTab(SEARCH_TAB, hasSearch)
    }

    private fun markTab(position: Int, active: Boolean) {
        val tab = tabs.getTabAt(position) ?: return
        tab.customView?.background = if (active) PunkStyle.filterHatching(this) else null
        tab.contentDescription = if (active) "${tab.text}, filter active" else tab.text
    }

    private fun updateFilterStatus() {
        statusView.visibility = if (!filtersLoaded && tabs.selectedTabPosition != SEARCH_TAB) View.VISIBLE else View.GONE
    }

    private fun loadTags() {
        Thread {
            val result = runCatching {
                DigikamLibrary(this).run { loadTags() to loadAlbums() }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val (tags, albums) = result.getOrElse {
                    statusView.text = "Unable to load filters: ${it.message}"
                    return@runOnUiThread
                }
                showTags(tags)
                if (!wallpaperTagsMode) {
                    childrenByAlbumId = albumChildren(albums)
                    albumAdapter = AlbumAdapter(flattenAlbums(albums), selectedAlbumIds, ::toggleAlbum)
                    albumsView.adapter = albumAdapter
                }
                filtersLoaded = true
                tagActions?.visibility = View.VISIBLE
                updateFilterStatus()
                updateTabHighlights()
            }
        }.start()
    }

    private fun showTags(newTags: List<DigikamLibrary.Tag>) {
        tags = newTags
        val tree = TagTree(tags)
        selectedTagIds.removeAll(tree.systemTagIds)
        saveSelectedTags()
        childrenById = tree.rows.map(TagTree.Row::tag).groupBy(DigikamLibrary.Tag::parentId)
        val existing = tagAdapter
        if (existing == null) {
            tagAdapter = TagAdapter(tree.rows, selectedTagIds, ::toggleTag).also { tagsView.adapter = it }
        } else {
            existing.updateTags(tree.rows)
        }
        updateTabHighlights()
    }

    private fun createTagActions() = LinearLayout(this).apply {
        visibility = View.GONE
        val onSaved: (DigikamLibrary.Tag) -> Unit = { tag ->
            showTags((tags.filterNot { it.id == tag.id } + tag).sortedBy { it.name })
        }
        addView(Button(context).apply {
            text = "New tag"
            PunkStyle.button(this)
            setOnClickListener { TagDialogs.edit(this@FilterActivity, tags, onSaved = onSaved) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(context).apply {
            text = "Edit tag"
            PunkStyle.button(this)
            setOnClickListener {
                val dialog = AlertDialog.Builder(this@FilterActivity)
                    .setTitle("Choose a tag to edit")
                    .setNegativeButton("Cancel", null)
                    .create()
                dialog.setView(TagPickerView(this@FilterActivity, tags, multiple = false, { false }, onClick = { id, _ ->
                    dialog.dismiss()
                    TagDialogs.edit(this@FilterActivity, tags, tags.first { it.id == id }, onSaved)
                }))
                TagDialogs.showPicker(dialog)
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }.also { tagActions = it }

    private fun toggleTag(tag: DigikamLibrary.Tag) {
        val subtree = buildSet {
            fun addChildren(current: DigikamLibrary.Tag) {
                if (!add(current.id)) return
                childrenById[current.id].orEmpty().forEach(::addChildren)
            }
            addChildren(tag)
        }
        if (tag.id in selectedTagIds) {
            selectedTagIds.removeAll(subtree)
        } else {
            selectedTagIds.addAll(subtree)
        }
        saveSelectedTags()
        updateTabHighlights()
        tagsView.adapter?.notifyDataSetChanged()
    }

    private fun albumChildren(albums: List<DigikamLibrary.Album>): Map<Long?, List<DigikamLibrary.Album>> {
        val albumsByPath = albums.associateBy { it.rootId to it.relativePath.trim('/') }
        return albums.groupBy { album ->
            val path = album.relativePath.trim('/')
            if (path.isEmpty()) {
                null
            } else {
                val parentPath = path.substringBeforeLast('/', "")
                albumsByPath[album.rootId to parentPath]?.id
            }
        }
    }

    private fun flattenAlbums(albums: List<DigikamLibrary.Album>): List<TreeAlbum> = buildList {
        fun addBranch(album: DigikamLibrary.Album, depth: Int) {
            add(TreeAlbum(album, depth))
            childrenByAlbumId[album.id].orEmpty().forEach { addBranch(it, depth + 1) }
        }
        childrenByAlbumId[null].orEmpty().forEach { addBranch(it, 0) }
    }

    private fun toggleAlbum(album: DigikamLibrary.Album) {
        val subtree = buildSet {
            fun addChildren(current: DigikamLibrary.Album) {
                add(current.id)
                childrenByAlbumId[current.id].orEmpty().forEach(::addChildren)
            }
            addChildren(album)
        }
        if (album.id in selectedAlbumIds) {
            selectedAlbumIds.removeAll(subtree)
        } else {
            selectedAlbumIds.addAll(subtree)
        }
        AppSettings.saveSelectedAlbumIds(this, selectedAlbumIds)
        updateTabHighlights()
        albumsView.adapter?.notifyDataSetChanged()
    }

    private fun saveSelectedTags() {
        if (wallpaperTagsMode) {
            AppSettings.saveWallpaperRotationTagIds(this, selectedTagIds)
            WallpaperRotation.schedule(this)
        } else {
            AppSettings.saveSelectedTagIds(this, selectedTagIds)
        }
    }

    private fun searchContainer(
        hint: String,
        list: RecyclerView,
        actions: View? = null,
        onQueryChanged: (String) -> Unit,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val input = EditText(this@FilterActivity).apply {
            this.hint = hint
            PunkStyle.input(this)
        }
        addView(input, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        actions?.let { addView(it, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
        addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        input.addTextChangedListener(object : TextWatcher {
            private var pendingSearch: Runnable? = null

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(editable: android.text.Editable?) {
                pendingSearch?.let(searchHandler::removeCallbacks)
                pendingSearch = Runnable { onQueryChanged(editable?.toString().orEmpty()) }
                searchHandler.postDelayed(pendingSearch!!, SEARCH_DEBOUNCE_MS)
            }
        })
    }

    private data class TreeAlbum(val album: DigikamLibrary.Album, val depth: Int)

    private class TagAdapter(
        private var tags: List<TagTree.Row>,
        private val selectedTagIds: Set<Long>,
        private val onTagClick: (DigikamLibrary.Tag) -> Unit,
    ) : RecyclerView.Adapter<TagViewHolder>() {
        private var query = ""

        fun updateTags(rows: List<TagTree.Row>) {
            tags = rows
            notifyDataSetChanged()
        }

        fun updateQuery(value: String): Int? {
            query = value
            notifyDataSetChanged()
            return tags.indexOfFirst { it.tag.name.contains(query, ignoreCase = true) }.takeIf { it >= 0 }
        }

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): TagViewHolder {
            val rowHeight = (56 * parent.resources.displayMetrics.density).toInt()
            val label = TextView(parent.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                textSize = 16f
                PunkStyle.title(this)
            }
            val checkBox = CheckBox(parent.context).apply { PunkStyle.checkBox(this) }
            return TagViewHolder(LinearLayout(parent.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    rowHeight,
                )
                PunkStyle.outlined(this)
                addView(label, LinearLayout.LayoutParams(0, rowHeight, 1f))
                addView(checkBox, LinearLayout.LayoutParams.WRAP_CONTENT, rowHeight)
            }, label, checkBox)
        }

        override fun onBindViewHolder(holder: TagViewHolder, position: Int) {
            val treeTag = tags[position]
            holder.label.apply {
                text = highlightedText(treeTag.tag.name, query)
                val density = resources.displayMetrics.density
                setPadding((24 * density).toInt() + PunkStyle.tagIndent(context, treeTag.depth), 0, 0, 0)
                setOnClickListener { onTagClick(treeTag.tag) }
            }
            holder.checkBox.apply {
                isChecked = treeTag.tag.id in selectedTagIds
                setOnClickListener { onTagClick(treeTag.tag) }
            }
        }

        override fun getItemCount() = tags.size
    }

    private class AlbumAdapter(
        private val albums: List<TreeAlbum>,
        private val selectedAlbumIds: Set<Long>,
        private val onAlbumClick: (DigikamLibrary.Album) -> Unit,
    ) : RecyclerView.Adapter<AlbumViewHolder>() {
        private var query = ""

        fun updateQuery(value: String): Int? {
            query = value
            notifyDataSetChanged()
            return albums.indexOfFirst { albumName(it.album).contains(query, ignoreCase = true) }.takeIf { it >= 0 }
        }

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): AlbumViewHolder {
            val rowHeight = (56 * parent.resources.displayMetrics.density).toInt()
            val label = TextView(parent.context).apply {
                gravity = Gravity.CENTER_VERTICAL
                textSize = 16f
                PunkStyle.title(this)
            }
            val checkBox = CheckBox(parent.context).apply { PunkStyle.checkBox(this) }
            return AlbumViewHolder(LinearLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, rowHeight)
                gravity = Gravity.CENTER_VERTICAL
                PunkStyle.outlined(this)
                addView(label, LinearLayout.LayoutParams(0, rowHeight, 1f))
                addView(checkBox, LinearLayout.LayoutParams.WRAP_CONTENT, rowHeight)
            }, label, checkBox)
        }

        override fun onBindViewHolder(holder: AlbumViewHolder, position: Int) {
            val treeAlbum = albums[position]
            holder.label.apply {
                text = highlightedText(albumName(treeAlbum.album), query)
                val density = resources.displayMetrics.density
                setPadding(((24 + treeAlbum.depth * 32) * density).toInt(), 0, 0, 0)
                setOnClickListener { onAlbumClick(treeAlbum.album) }
            }
            holder.checkBox.apply {
                isChecked = treeAlbum.album.id in selectedAlbumIds
                setOnClickListener { onAlbumClick(treeAlbum.album) }
            }
        }

        override fun getItemCount() = albums.size

        private fun albumName(album: DigikamLibrary.Album) =
            album.relativePath.trim('/').substringAfterLast('/').ifEmpty { "/" }
    }

    private class TagViewHolder(
        view: View,
        val label: TextView,
        val checkBox: CheckBox,
    ) : RecyclerView.ViewHolder(view)

    private class AlbumViewHolder(
        view: View,
        val label: TextView,
        val checkBox: CheckBox,
    ) : RecyclerView.ViewHolder(view)

    companion object {
        const val EXTRA_WALLPAPER_TAGS_MODE = "wallpaper_tags_mode"
        internal const val EXTRA_LIBRARY_KEY = "filter_library_key"
        internal const val EXTRA_SHOW_SEARCH = "show_search_tab"
        internal const val EXTRA_SEARCH_TEXT = "filter_search_text"
        internal const val EXTRA_SEARCH_REFERENCE = "filter_search_reference"
        private const val TAGS_TAB = 0
        private const val ALBUMS_TAB = 1
        private const val SEARCH_TAB = 2
        private const val SELECTED_TAB = "selected_filter_tab"
        private const val SEARCH_DRAFT = "filter_search_draft"
        const val SEARCH_DEBOUNCE_MS = 300L

        fun highlightedText(text: String, query: String): CharSequence {
            if (query.isBlank()) return text

            val result = SpannableString(text)
            var start = text.indexOf(query, ignoreCase = true)
            while (start >= 0) {
                result.setSpan(
                    BackgroundColorSpan(Color.YELLOW),
                    start,
                    start + query.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
                start = text.indexOf(query, start + query.length, ignoreCase = true)
            }
            return result
        }
    }
}
