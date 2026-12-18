package ru.example.ninexfifteen

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.fragment.app.FragmentActivity
import androidx.work.ExistingWorkPolicy

internal object SearchEdition {
    const val enabled = true

    fun createGallery(
        activity: FragmentActivity,
        savedState: Bundle?,
        source: () -> DigikamLibrary.Source?,
        reloadPhotos: () -> Unit,
        showPhotos: () -> Unit,
        renderPhotos: (List<DigikamLibrary.Photo>, Map<Long, Float>?) -> Unit,
        openSearchTab: () -> Unit,
    ): GallerySearch = SemanticGallerySearch(activity, savedState, source, reloadPhotos, showPhotos, renderPhotos, openSearchTab)

    fun createSearchTab(
        activity: FilterActivity,
        libraryKey: String?,
        initialText: String,
        referenceTitle: String?,
        onTextChanged: (String) -> Unit,
    ): View = semanticSearchTab(activity, libraryKey, initialText, referenceTitle, onTextChanged)

    fun onPhotosCatalogued(context: Context) {
        // A running scan may have taken its catalog snapshot before Sort Photos committed.
        SemanticIndexWorker.requestUpdate(context, ExistingWorkPolicy.REPLACE)
    }
}
