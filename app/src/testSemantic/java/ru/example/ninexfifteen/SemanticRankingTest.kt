package ru.example.ninexfifteen

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SemanticRankingTest {
    @Test
    fun `vectors round trip as normalized floats`() {
        val vector = requireNotNull(normalizeEmbedding(floatArrayOf(3f, 4f)))
        assertArrayEquals(floatArrayOf(0.6f, 0.8f), decodeEmbedding(encodeEmbedding(vector), 2), 0.00001f)
        assertNull(normalizeEmbedding(floatArrayOf(0f, 0f)))
        assertNull(normalizeEmbedding(floatArrayOf(Float.NaN)))
        assertNull(decodeEmbedding(byteArrayOf(1, 2), 2))
    }

    @Test
    fun `top matches include negative scores and break ties by image ID`() {
        val ranking = SemanticRanking(floatArrayOf(1f, 0f), limit = 3)
        ranking.offer(9L, floatArrayOf(-1f, 0f))
        ranking.offer(5L, floatArrayOf(0f, 1f))
        ranking.offer(2L, floatArrayOf(0f, -1f))
        ranking.offer(3L, floatArrayOf(0.6f, 0.8f))
        assertEquals(listOf(3L, 2L, 5L), ranking.results().map { it.imageId })

        val negative = SemanticRanking(floatArrayOf(1f, 0f), limit = 1)
        negative.offer(9L, floatArrayOf(-1f, 0f))
        assertEquals(-1f, negative.results().single().score, 0f)
    }

    @Test
    fun `stale files cannot displace valid results`() {
        val ranking = SemanticRanking(floatArrayOf(1f, 0f), limit = 1)
        ranking.offer(1L, floatArrayOf(1f, 0f)) { false }
        ranking.offer(2L, floatArrayOf(0f, 1f))
        assertEquals(2L, ranking.results().single().imageId)
    }
}
