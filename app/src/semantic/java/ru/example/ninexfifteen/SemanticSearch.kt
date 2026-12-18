package ru.example.ninexfifteen

import android.content.Context
import androidx.work.WorkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal sealed class SemanticQuery {
    data class Text(val text: String) : SemanticQuery()
    data class Image(val relativePath: String) : SemanticQuery()

    val title: String get() = when (this) {
        is Text -> "Search: $text"
        is Image -> "Similar to ${relativePath.substringAfterLast('/')}"
    }
}

internal suspend fun searchPhotos(
    context: Context,
    source: DigikamLibrary.Source,
    candidates: List<DigikamLibrary.Photo>,
    query: SemanticQuery,
): List<SemanticMatch> = withContext(Dispatchers.IO) {
    if (candidates.isEmpty()) return@withContext emptyList()
    val index = SemanticIndex(context, source)
    if (!index.hasEmbeddings()) return@withContext emptyList()
    val reference = (query as? SemanticQuery.Image)?.relativePath
    val embedding = SemanticEncoder(context).use { encoder ->
        when (query) {
            is SemanticQuery.Text -> encoder.embedText(query.text)
            is SemanticQuery.Image -> {
                val file = index.resolve(query.relativePath)
                checkNotNull(file?.let(encoder::embedImage)) { "The reference photo is missing or cannot be decoded." }
            }
        }
    }
    index.search(candidates, embedding, reference) { ensureActive() }
}

internal fun latestIndexWork(infos: List<WorkInfo>): WorkInfo? = infos.firstOrNull { !it.state.isFinished }
    ?: infos.maxByOrNull { info ->
        info.tags.firstOrNull { it.startsWith(SemanticIndexWorker.REQUEST_TIME_TAG) }
            ?.substringAfter(SemanticIndexWorker.REQUEST_TIME_TAG)?.toLongOrNull() ?: 0L
    }

internal fun WorkInfo.indexes(libraryKey: String, revision: String): Boolean =
    state == WorkInfo.State.SUCCEEDED && outputData.getString(SemanticIndexWorker.SOURCE) == libraryKey &&
        outputData.getString(SemanticIndexWorker.REVISION) == revision

internal fun indexStatus(work: WorkInfo?, libraryKey: String, revision: String): String = when (work?.state) {
    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> "Index update queued. It needs available storage and enough battery."
    WorkInfo.State.RUNNING -> {
        val scanned = work.progress.getInt(SemanticIndexWorker.SCANNED, 0)
        val total = work.progress.getInt(SemanticIndexWorker.TOTAL, 0)
        if (scanned == 0) "Reading photo catalog…" else "Indexing: $scanned of $total photos checked."
    }
    WorkInfo.State.SUCCEEDED -> {
        if (work.indexes(libraryKey, revision)) {
            val indexed = work.outputData.getInt(SemanticIndexWorker.INDEXED, 0)
            val unavailable = work.outputData.getInt(SemanticIndexWorker.UNAVAILABLE, 0)
            if (unavailable > 0) "$indexed indexed · $unavailable missing or unreadable." else "$indexed photos indexed."
        } else {
            "Update the index for this library."
        }
    }
    WorkInfo.State.FAILED -> work.outputData.getString(SemanticIndexWorker.ERROR) ?: "Index update failed."
    WorkInfo.State.CANCELLED, null -> "Build the local index to search your photos."
}
