package ru.example.ninexfifteen

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class SemanticIndexWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        if (inputData.getBoolean(PERIODIC_TICK, false)) {
            if (AppSettings.hasLibraryAccess(context)) enqueueScan(context, ExistingWorkPolicy.KEEP)
            return@withContext Result.success()
        }
        scanMutex.withLock { scanCatalog(context) }
    }

    private suspend fun scanCatalog(context: Context): Result {
        if (!AppSettings.hasLibraryAccess(context)) return failure("Library permission is required")

        return try {
            val coroutineContext = currentCoroutineContext()
            val started = SystemClock.elapsedRealtime()
            val tree = AppSettings.rootFolderUri(context)
            val catalog = DigikamLibrary(context).loadSemanticCatalog()
                ?: return failure("digikam4.db was not found")
            val index = SemanticIndex(context, catalog.source)
            val previous = index.snapshot()
            val photoIds = catalog.photos.mapTo(mutableSetOf(), DigikamLibrary.Photo::id)
            coroutineContext.ensureActive()
            index.prune(previous.keys - photoIds)

            var indexed = 0
            var unavailable = 0
            var lastProgress = 0L
            val updates = ArrayList<SemanticIndex.Update>(BATCH_SIZE)
            val encoder = lazy { SemanticEncoder(context) }
            try {
                for ((position, photo) in catalog.photos.withIndex()) {
                    coroutineContext.ensureActive()
                    if (tree != AppSettings.rootFolderUri(context) || SystemClock.elapsedRealtime() - started >= SLICE_MS) {
                        if (updates.isNotEmpty()) index.write(updates)
                        return Result.retry()
                    }

                    val file = index.resolve(photo.relativePath)
                    val stamp = file?.let(SemanticIndex.FileStamp::read)
                    val cached = previous[photo.id]
                    val embedded = when {
                        stamp == null -> {
                            if (cached != null) updates.add(SemanticIndex.Update(photo, null, null))
                            false
                        }
                        cached?.matches(photo) == true && cached.stamp == stamp -> cached.embedded
                        else -> {
                            val vector = encoder.value.embedImage(file)
                            // Syncthing may replace the file while it is being decoded.
                            val unchanged = SemanticIndex.FileStamp.read(file) == stamp
                            updates.add(SemanticIndex.Update(photo, stamp.takeIf { unchanged }, vector.takeIf { unchanged }))
                            unchanged && vector != null
                        }
                    }
                    if (embedded) indexed++ else unavailable++

                    if (updates.size == BATCH_SIZE) {
                        index.write(updates)
                        updates.clear()
                    }
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastProgress >= PROGRESS_INTERVAL_MS) {
                        setProgress(workDataOf(SCANNED to position + 1, TOTAL to catalog.photos.size))
                        lastProgress = now
                    }
                }
                if (updates.isNotEmpty()) index.write(updates)
            } finally {
                if (encoder.isInitialized()) encoder.value.close()
            }
            Result.success(workDataOf(
                INDEXED to indexed, UNAVAILABLE to unavailable, SOURCE to catalog.source.key, REVISION to index.revision,
            ))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("SemanticIndex", "Indexing failed", error)
            failure("Could not update the photo index")
        }
    }

    private fun failure(message: String): Result = Result.failure(workDataOf(ERROR to message))

    companion object {
        internal const val SCANNED = "scanned"
        internal const val TOTAL = "total"
        internal const val INDEXED = "indexed"
        internal const val UNAVAILABLE = "unavailable"
        internal const val ERROR = "error"
        internal const val SOURCE = "source"
        internal const val REVISION = "revision"
        internal const val REQUEST_TIME_TAG = "semantic-request-time:"
        private const val PERIODIC_TICK = "periodic-tick"
        private const val BATCH_SIZE = 16
        private const val PROGRESS_INTERVAL_MS = 750L
        // Stay within WorkManager's ordinary execution window. Committed batches survive retries.
        private const val SLICE_MS = 6 * 60_000L
        private val constraints = Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build()
        // Replaced work can still be finishing a native inference or SQLite write.
        private val scanMutex = Mutex()

        internal fun requestUpdate(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
            enqueueScan(context, policy)
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                SEMANTIC_PERIODIC_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SemanticIndexWorker>(12, TimeUnit.HOURS)
                    .setInitialDelay(12, TimeUnit.HOURS)
                    .setInputData(workDataOf(PERIODIC_TICK to true))
                    .build(),
            )
        }

        private fun enqueueScan(context: Context, policy: ExistingWorkPolicy) {
            val work = OneTimeWorkRequestBuilder<SemanticIndexWorker>()
                .addTag("$REQUEST_TIME_TAG${System.currentTimeMillis()}")
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(SEMANTIC_SCAN_WORK, policy, work)
        }
    }
}
