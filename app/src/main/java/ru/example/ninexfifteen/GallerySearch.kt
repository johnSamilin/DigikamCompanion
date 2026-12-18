package ru.example.ninexfifteen

import android.content.Intent
import android.os.Bundle
import android.view.View

internal interface GallerySearch {
    val banner: View
    val isActive: Boolean
    fun putFilterState(intent: Intent)
    fun applyTextFilter(text: String)
    fun saveState(state: Bundle)
    fun findSimilar(photoPath: String)
    fun clear()
    fun cancelSearch()
    fun showResults(photos: List<DigikamLibrary.Photo>): Boolean
}

internal const val SEMANTIC_SCAN_WORK = "semantic-photo-index"
internal const val SEMANTIC_PERIODIC_WORK = "$SEMANTIC_SCAN_WORK-periodic"
