package ru.example.ninexfifteen

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.PriorityQueue
import kotlin.math.sqrt

internal data class SemanticMatch(val imageId: Long, val score: Float)

internal class SemanticRanking(private val query: FloatArray, private val limit: Int) {
    private val order = compareByDescending<SemanticMatch> { it.score }.thenBy { it.imageId }
    private val best = PriorityQueue(limit, order.reversed())

    // Both the query and stored vectors are unit length, so the dot product is cosine similarity.
    fun offer(imageId: Long, vector: FloatArray, isCurrent: () -> Boolean = { true }) {
        var score = 0f
        for (index in query.indices) score += query[index] * vector[index]
        if (!score.isFinite()) return

        val match = SemanticMatch(imageId, score.coerceIn(-1f, 1f))
        if (best.size == limit && order.compare(match, best.element()) >= 0) return
        if (!isCurrent()) return
        if (best.size == limit) best.remove()
        best.add(match)
    }

    fun results(): List<SemanticMatch> = best.sortedWith(order)
}

internal fun normalizeEmbedding(vector: FloatArray): FloatArray? {
    val norm = sqrt(vector.sumOf { it.toDouble() * it })
    if (!norm.isFinite() || norm == 0.0) return null
    return FloatArray(vector.size) { (vector[it] / norm).toFloat() }
}

internal fun encodeEmbedding(vector: FloatArray): ByteArray =
    ByteBuffer.allocate(vector.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
        asFloatBuffer().put(vector)
    }.array()

internal fun decodeEmbedding(bytes: ByteArray, dimensions: Int): FloatArray? {
    if (bytes.size != dimensions * Float.SIZE_BYTES) return null
    return FloatArray(dimensions).also {
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it)
    }
}
