package com.voxnib.studio.ai

/**
 * Pure text-shaping helpers for rendering very long reasoning/thinking blocks.
 * No Android or Compose types, so everything here is JVM testable.
 *
 * Long thinking is kept smooth by only laying out a bounded window while it streams and by
 * splitting the finished text into small chunks that a LazyColumn can virtualize.
 */
object ThinkingTextFormatter {

    /** Collapsed live preview while reasoning is still streaming. */
    const val STREAM_TAIL_CHARS = 700

    /** Expanded live window while reasoning is still streaming (the newest part is what matters). */
    const val STREAM_WINDOW_CHARS = 4_000

    /** Maximum characters per chunk handed to a single Text node. */
    const val CHUNK_CHARS = 1_200

    /** Last [maxChars] characters of [text], prefixed with an ellipsis when truncated. */
    fun tail(text: String, maxChars: Int = STREAM_TAIL_CHARS): String {
        if (maxChars <= 0) return ""
        if (text.length <= maxChars) return text
        var start = text.length - maxChars
        // Never start on a low surrogate (would render a replacement glyph).
        if (start in 1 until text.length && text[start].isLowSurrogate()) start++
        // Prefer a clean line start when one is close to the cut.
        val newline = text.indexOf('\n', start)
        if (newline in start until (start + 80).coerceAtMost(text.length - 1)) {
            start = newline + 1
        }
        return "…" + text.substring(start)
    }

    /** Text window to render while reasoning streams. */
    fun windowForStreaming(text: String, maxChars: Int = STREAM_WINDOW_CHARS): String {
        if (text.length <= maxChars) return text
        var start = text.length - maxChars
        if (start in 1 until text.length && text[start].isLowSurrogate()) start++
        val newline = text.indexOf('\n', start)
        if (newline in start until (start + 80).coerceAtMost(text.length - 1)) {
            start = newline + 1
        }
        return "…\n" + text.substring(start)
    }

    /**
     * Splits [text] into chunks of at most [maxChars] characters, preferring newline boundaries
     * so a LazyColumn can virtualize a 10k+ character block instead of laying out one huge Text.
     */
    fun chunk(text: String, maxChars: Int = CHUNK_CHARS): List<String> {
        if (text.isEmpty()) return emptyList()
        val limit = maxChars.coerceAtLeast(1)
        if (text.length <= limit) return listOf(text)
        val chunks = ArrayList<String>((text.length / limit) + 2)
        val current = StringBuilder(minOf(limit, 512))

        fun flush() {
            if (current.isNotEmpty()) {
                chunks.add(current.toString())
                current.setLength(0)
            }
        }

        for (line in text.split('\n')) {
            if (line.length > limit) {
                // Line itself is longer than a chunk: flush, then hard-split it.
                flush()
                var i = 0
                while (i < line.length) {
                    var end = minOf(i + limit, line.length)
                    if (end < line.length && line[end].isLowSurrogate()) end--
                    if (end <= i) end = minOf(i + limit, line.length)
                    chunks.add(line.substring(i, end))
                    i = end
                }
                continue
            }
            if (current.length + line.length + 1 > limit) flush()
            current.append(line).append('\n')
            if (current.length >= limit) flush()
        }
        flush()
        return chunks
    }
}
