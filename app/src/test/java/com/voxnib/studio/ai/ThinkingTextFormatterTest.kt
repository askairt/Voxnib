package com.voxnib.studio.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkingTextFormatterTest {

    @Test
    fun `tail keeps short text untouched`() {
        assertEquals("short thought", ThinkingTextFormatter.tail("short thought", 100))
    }

    @Test
    fun `tail returns only the newest characters prefixed with an ellipsis`() {
        val text = (1..500).joinToString("\n") { "line $it" }
        val tail = ThinkingTextFormatter.tail(text, 60)
        assertTrue(tail.startsWith("…"))
        assertTrue(tail.length <= 61)
        assertTrue(text.endsWith(tail.removePrefix("…")))
        assertTrue(tail.removePrefix("…").length <= 60)
    }

    @Test
    fun `tail does not split a surrogate pair`() {
        val emoji = "\uD83D\uDE00" // single code point, two chars
        val text = "aaa$emoji"
        val tail = ThinkingTextFormatter.tail(text, 3)
        // Cutting at 3 chars would start on a low surrogate; it must back off by one.
        assertFalse(tail.removePrefix("…").first().isLowSurrogate())
        assertEquals("…a$emoji", tail)
    }

    @Test
    fun `streaming window keeps short text and trims long text`() {
        assertEquals("small", ThinkingTextFormatter.windowForStreaming("small", 100))
        val text = (1..400).joinToString("\n") { "row $it" }
        val window = ThinkingTextFormatter.windowForStreaming(text, 120)
        assertTrue(window.startsWith("…\n"))
        assertTrue(text.endsWith(window.removePrefix("…\n")))
        assertTrue(window.length <= 123)
    }

    @Test
    fun `chunk returns a single chunk when text fits`() {
        assertEquals(listOf("abc"), ThinkingTextFormatter.chunk("abc", 100))
        assertEquals(emptyList<String>(), ThinkingTextFormatter.chunk("", 100))
    }

    @Test
    fun `chunk never exceeds the limit and preserves content`() {
        val text = (1..300).joinToString("\n") { "thinking line number $it with some extra words" }
        val chunks = ThinkingTextFormatter.chunk(text, 120)
        assertTrue(chunks.size > 1)
        chunks.forEach { chunk ->
            assertTrue("chunk too long: ${chunk.length}", chunk.length <= 120)
        }
        val rejoined = chunks.joinToString("").replace(Regex("\\s+"), " ").trim()
        val expected = text.replace(Regex("\\s+"), " ").trim()
        assertEquals(expected, rejoined)
    }

    @Test
    fun `chunk hard-splits a single very long line`() {
        val line = "x".repeat(1000)
        val chunks = ThinkingTextFormatter.chunk(line, 100)
        assertTrue(chunks.size >= 10)
        chunks.forEach { assertTrue(it.length <= 100) }
        assertEquals(1000, chunks.sumOf { it.trimEnd('\n').length })
    }

    @Test
    fun `chunk does not start a chunk on a low surrogate`() {
        val text = "y".repeat(9) + "\uD83D\uDE00" + "z".repeat(40)
        val chunks = ThinkingTextFormatter.chunk(text, 10)
        chunks.forEach { chunk ->
            assertFalse(chunk.first().isLowSurrogate())
            assertTrue(chunk.length <= 10)
        }
    }

    @Test
    fun `ten thousand characters stay within bounded chunks`() {
        val text = (1..2000).joinToString("\n") { "step $it: reasoning about the voxel palette and silhouette" }
        assertTrue(text.length > 10_000)
        val chunks = ThinkingTextFormatter.chunk(text)
        assertTrue(chunks.size > 10)
        chunks.forEach { assertTrue(it.length <= ThinkingTextFormatter.CHUNK_CHARS) }
    }
}
