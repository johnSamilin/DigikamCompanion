package ru.example.ninexfifteen

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ClipTokenizerTest {
    private val tokenizer = ClipTokenizer(
        mapOf("h" to 1, "i</w>" to 2, "hi</w>" to 3, "!</w>" to 4, "Ã" to 5, "©</w>" to 6),
        sequenceOf("#version: 0.2", "h i</w>"),
    )

    @Test
    fun `tokenizes case-insensitive words through BPE and maps UTF-8 bytes`() {
        val expected = LongArray(77) { 49407L }
        longArrayOf(49406, 3, 4, 5, 6).copyInto(expected)
        val tokens = tokenizer.encode("  Hi! É  ")
        assertArrayEquals(expected, tokens.ids)
        assertArrayEquals(LongArray(77) { if (it < 6) 1L else 0L }, tokens.mask)
    }

    @Test
    fun `truncates long queries while retaining the end token and its mask`() {
        val tokens = tokenizer.encode("hi ".repeat(100))
        assertArrayEquals(
            LongArray(77) { when (it) { 0 -> 49406L; 76 -> 49407L; else -> 3L } },
            tokens.ids,
        )
        assertArrayEquals(LongArray(77) { 1L }, tokens.mask)
    }
}
