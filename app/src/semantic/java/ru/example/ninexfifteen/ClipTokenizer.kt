package ru.example.ninexfifteen

import java.text.Normalizer
import java.util.Locale

internal class ClipTokenizer(private val vocabulary: Map<String, Int>, merges: Sequence<String>) {
    private val ranks = merges.filter { it.isNotBlank() && !it.startsWith("#version:") }
        .withIndex().associate { (rank, pair) -> pair to rank }

    data class Tokens(val ids: LongArray, val mask: LongArray)

    fun encode(query: String): Tokens {
        val ids = LongArray(CONTEXT_LENGTH) { END_TOKEN }
        val mask = LongArray(CONTEXT_LENGTH)
        ids[0] = START_TOKEN
        val text = Normalizer.normalize(query, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        val pieces = WORDS.findAll(text).flatMap { bpe(it.value).asSequence() }.take(CONTEXT_LENGTH - 2)
        var position = 1
        for (piece in pieces) ids[position++] = vocabulary.getValue(piece).toLong()
        mask.fill(1L, toIndex = position + 1)
        return Tokens(ids, mask)
    }

    private fun bpe(word: String): List<String> {
        var pieces = word.toByteArray(Charsets.UTF_8).map { BYTE_ALPHABET[it.toInt() and 255].toString() }
            .toMutableList()
        pieces[pieces.lastIndex] += "</w>"
        while (pieces.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestIndex = -1
            for (i in 0 until pieces.lastIndex) {
                val rank = ranks["${pieces[i]} ${pieces[i + 1]}"] ?: continue
                if (rank < bestRank) {
                    bestRank = rank
                    bestIndex = i
                }
            }
            if (bestIndex == -1) break
            val left = pieces[bestIndex]
            val right = pieces[bestIndex + 1]
            pieces = buildList {
                var i = 0
                while (i < pieces.size) {
                    if (pieces[i] == left && pieces.getOrNull(i + 1) == right) {
                        add(left + right)
                        i += 2
                    } else {
                        add(pieces[i++])
                    }
                }
            }.toMutableList()
        }
        return pieces
    }

    companion object {
        const val CONTEXT_LENGTH = 77
        const val START_TOKEN = 49406L
        const val END_TOKEN = 49407L
        private val WORDS = Regex("'s|'t|'re|'ve|'m|'ll|'d|[\\p{L}]+|[\\p{N}]|[^\\p{javaWhitespace}\\p{Z}\\p{L}\\p{N}]+")
        private val BYTE_ALPHABET = CharArray(256).apply {
            var extra = 256
            for (byte in indices) {
                this[byte] = when (byte) {
                    in 33..126, in 161..172, in 174..255 -> byte.toChar()
                    else -> extra++.toChar()
                }
            }
        }
    }
}
