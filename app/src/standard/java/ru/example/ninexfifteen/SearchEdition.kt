package ru.example.ninexfifteen

import android.content.Context
import android.os.Bundle
import android.view.View
import androidx.fragment.app.FragmentActivity

@Suppress("UNUSED_PARAMETER")
internal object SearchEdition {
    const val enabled = false

    fun createGallery(
        activity: FragmentActivity,
        savedState: Bundle?,
        source: () -> DigikamLibrary.Source?,
        reloadPhotos: () -> Unit,
        showPhotos: () -> Unit,
        renderPhotos: (List<DigikamLibrary.Photo>, Map<Long, Float>?) -> Unit,
        openSearchTab: () -> Unit,
    ): GallerySearch? = null

    fun createSearchTab(
        activity: FilterActivity,
        libraryKey: String?,
        initialText: String,
        referenceTitle: String?,
        onTextChanged: (String) -> Unit,
    ): View? = null

    fun onPhotosCatalogued(context: Context) = Unit
}
