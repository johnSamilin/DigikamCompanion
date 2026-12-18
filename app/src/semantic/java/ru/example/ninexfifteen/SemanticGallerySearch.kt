package ru.example.ninexfifteen

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

internal class SemanticGallerySearch(
    private val activity: FragmentActivity,
    savedState: Bundle?,
    private val source: () -> DigikamLibrary.Source?,
    private val reloadPhotos: () -> Unit,
    showPhotos: () -> Unit,
    private val renderPhotos: (List<DigikamLibrary.Photo>, Map<Long, Float>?) -> Unit,
    openSearchTab: () -> Unit,
) : GallerySearch {
    private var query: SemanticQuery? = savedState?.getString(SEARCH_TEXT)?.let { SemanticQuery.Text(it) }
        ?: savedState?.getString(SEARCH_REFERENCE)?.let { SemanticQuery.Image(it) }
    private var searchJob: Job? = null
    private var searchMessage = ""
    private var latestWork: WorkInfo? = null
    private val revision by lazy { SemanticIndex.revision(activity.applicationContext) }

    override val isActive: Boolean get() = query != null

    private val status = TextView(activity).apply {
        maxLines = 4
        setPadding(24, 12, 16, 12)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        PunkStyle.label(this)
        setOnClickListener { openSearchTab() }
    }

    override val banner = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        addView(status, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(activity).apply {
            text = "Clear search"
            PunkStyle.button(this, primary = false)
            setOnClickListener {
                clear()
                showPhotos()
            }
        })
    }

    init {
        WorkManager.getInstance(activity).getWorkInfosForUniqueWorkLiveData(SEMANTIC_SCAN_WORK).observe(activity) { infos ->
            val work = latestIndexWork(infos.orEmpty())
            val previous = latestWork
            latestWork = work
            val library = source()
            if (isActive && library != null && work != null &&
                (work.id != previous?.id || work.state != previous.state) && work.indexes(library.key, revision)
            ) {
                reloadPhotos()
            }
            updateBanner()
        }
    }

    override fun putFilterState(intent: Intent) {
        when (val current = query) {
            is SemanticQuery.Text -> intent.putExtra(FilterActivity.EXTRA_SEARCH_TEXT, current.text)
            is SemanticQuery.Image -> intent.putExtra(FilterActivity.EXTRA_SEARCH_REFERENCE, current.title)
            null -> Unit
        }
    }

    override fun applyTextFilter(text: String) {
        clear()
        if (text.isNotBlank()) query = SemanticQuery.Text(text.trim())
    }

    override fun saveState(state: Bundle) {
        when (val current = query) {
            is SemanticQuery.Text -> state.putString(SEARCH_TEXT, current.text)
            is SemanticQuery.Image -> state.putString(SEARCH_REFERENCE, current.relativePath)
            null -> Unit
        }
    }

    override fun findSimilar(photoPath: String) {
        val library = source() ?: return
        val relativePath = File(photoPath).relativeToOrNull(library.root) ?: return
        query = SemanticQuery.Image(relativePath.invariantSeparatorsPath)
    }

    override fun clear() {
        query = null
        banner.visibility = View.GONE
        cancelSearch()
    }

    override fun cancelSearch() {
        searchJob?.cancel()
    }

    override fun showResults(photos: List<DigikamLibrary.Photo>): Boolean {
        cancelSearch()
        val current = query ?: return false
        val library = source() ?: return false
        val work = latestWork
        if (work == null || (work.state.isFinished && !work.indexes(library.key, revision))) {
            SemanticIndexWorker.requestUpdate(activity)
        }
        banner.visibility = View.VISIBLE
        searchMessage = "Searching…"
        updateBanner()
        renderPhotos(emptyList(), emptyMap())
        searchJob = activity.lifecycleScope.launch {
            try {
                val matches = searchPhotos(activity.applicationContext, library, photos, current)
                val byId = photos.associateBy(DigikamLibrary.Photo::id)
                renderPhotos(matches.mapNotNull { byId[it.imageId] }, matches.associate { it.imageId to it.score })
                searchMessage = if (matches.isEmpty()) "No indexed matches in the current filters." else "Ranked by similarity"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("SemanticSearch", "Search failed", error)
                searchMessage = "Could not search the local index. Check that the photo is readable and try again."
            }
            updateBanner()
        }
        return true
    }

    private fun updateBanner() {
        val current = query ?: return
        val library = source() ?: return
        status.text = "${current.title}\n$searchMessage\n${indexStatus(latestWork, library.key, revision)}"
    }

    private companion object {
        const val SEARCH_TEXT = "semantic_search_text"
        const val SEARCH_REFERENCE = "semantic_search_reference"
    }
}
