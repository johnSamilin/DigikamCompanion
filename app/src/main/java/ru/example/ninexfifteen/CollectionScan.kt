package ru.example.ninexfifteen

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object CollectionScan {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val current = MutableStateFlow<State?>(null)
    val state = current.asStateFlow()
    private var catalogRevision = 0L

    fun start(context: Context) {
        if (current.value is State.Running) return
        val application = context.applicationContext
        val tree = AppSettings.rootFolderUri(application)
        current.value = State.Running(tree, catalogRevision)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val outcome = runCatching { DigikamLibrary(application).discoverPhotos(tree) }
                if ((outcome.getOrNull()?.added ?: 0) > 0 && AppSettings.rootFolderUri(application) == tree) {
                    runCatching { SearchEdition.onPhotosCatalogued(application) }.onFailure {
                        Log.w("CollectionScan", "Could not schedule semantic indexing", it)
                    }
                }
                outcome
            }
            if ((result.getOrNull()?.added ?: 0) > 0) catalogRevision++
            current.value = State.Finished(tree, catalogRevision, result)
        }
    }

    // Keep successful writes visible to screens that resume after a later scan reports no changes.
    sealed class State(val tree: Uri?, val catalogRevision: Long) {
        class Running(tree: Uri?, catalogRevision: Long) : State(tree, catalogRevision)
        class Finished(tree: Uri?, catalogRevision: Long, val result: Result<DigikamCollectionImporter.Result>) :
            State(tree, catalogRevision)

        fun message(context: Context): String = when (this) {
            is Running -> context.getString(R.string.collection_scan_running)
            is Finished -> result.fold(
                onSuccess = { outcome ->
                    val added = if (outcome.added == 0) context.getString(R.string.collection_scan_no_new)
                    else context.resources.getQuantityString(R.plurals.collection_scan_added, outcome.added, outcome.added)
                    if (outcome.skipped == 0) added
                    else "$added ${context.resources.getQuantityString(R.plurals.collection_scan_skipped, outcome.skipped, outcome.skipped)}"
                },
                onFailure = { context.getString(R.string.collection_scan_failed, it.message ?: it.javaClass.simpleName) },
            )
        }
    }
}
