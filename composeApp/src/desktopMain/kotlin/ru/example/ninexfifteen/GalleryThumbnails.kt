package ru.example.ninexfifteen

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val thumbnailDispatcher = Dispatchers.IO.limitedParallelism(2)

internal class GalleryThumbnails(private val maxBytes: Long = 48L * 1024 * 1024) {
    private data class Key(val photo: Photo, val size: Int)

    private val images = LinkedHashMap<Key, ImageBitmap>(16, 0.75f, true)
    private var bytes = 0L

    suspend fun load(photo: Photo, size: Int, decode: () -> ImageBitmap?): ImageBitmap? {
        val key = Key(photo, size)
        synchronized(images) { images[key] }?.let { return it }
        return withContext(thumbnailDispatcher) {
            synchronized(images) { images[key] } ?: decode()?.also { store(key, it) }
        }
    }

    private fun store(key: Key, image: ImageBitmap) = synchronized(images) {
        if (image.byteSize > maxBytes) return@synchronized
        bytes += image.byteSize - (images.put(key, image)?.byteSize ?: 0L)
        val oldest = images.values.iterator()
        while (bytes > maxBytes) {
            bytes -= oldest.next().byteSize
            oldest.remove()
        }
    }

    private val ImageBitmap.byteSize: Long get() = width.toLong() * height * 4
}
