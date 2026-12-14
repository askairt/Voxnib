package com.voxnib.studio.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GifEncoderTest {

    private fun paletteMaxChannel(gif: ByteArray): Int {
        val packed = gif[10].toInt() and 0xFF
        assertTrue("missing global colour table", (packed and 0x80) != 0)
        val entries = 1 shl ((packed and 0x07) + 1)
        var maxChannel = 0
        for (i in 0 until entries) {
            for (c in 0..2) {
                val v = gif[13 + i * 3 + c].toInt() and 0xFF
                if (v > maxChannel) maxChannel = v
            }
        }
        return maxChannel
    }

    private fun paletteEntryCount(gif: ByteArray): Int {
        val packed = gif[10].toInt() and 0xFF
        return 1 shl ((packed and 0x07) + 1)
    }

    @Test
    fun paletteKeepsHighlightsOnATopHeavyDarkScene() {
        // Mirrors the night render: almost the whole frame is a narrow dark gradient
        // plus a small, very bright emissive spot. Building the palette from the first
        // distinct colours in scan order used to spend every slot on the dark gradient
        // and drop the highlight entirely, which turned the turntable GIF dull red.
        val w = 64
        val h = 64
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val v = 8 + (y * 2) // 8..134 dark ramp
                pixels[y * w + x] = (0xFF shl 24) or (v shl 16) or (v shl 8) or (v + 6)
            }
        }
        for (y in 40..42) {
            for (x in 30..33) {
                pixels[y * w + x] = (0xFF shl 24) or (255 shl 16) or (250 shl 8) or 240
            }
        }

        val gif = GifEncoder.encodeStreaming(
            width = w,
            height = h,
            frameCount = 1,
            durationAt = { 100 },
            pixelsAt = { pixels }
        )

        assertEquals("GIF89a", String(gif, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B, gif[gif.size - 1].toInt() and 0xFF)
        assertEquals(256, paletteEntryCount(gif))

        val maxChannel = paletteMaxChannel(gif)
        assertTrue(
            "palette must retain the bright emissive highlight, brightest channel was $maxChannel",
            maxChannel > 200
        )
    }

    @Test
    fun paletteSpansTheFullRangeAcrossMultipleFrames() {
        // Frame 0 is entirely dark, frame 1 contains the only bright content.
        // A palette sampled from frame 0 alone would miss it.
        val w = 32
        val h = 32
        val dark = IntArray(w * h) { (0xFF shl 24) or (10 shl 16) or (12 shl 8) or 20 }
        val bright = IntArray(w * h) { (0xFF shl 24) or (240 shl 16) or (210 shl 8) or 120 }

        val gif = GifEncoder.encodeStreaming(
            width = w,
            height = h,
            frameCount = 2,
            durationAt = { 90 },
            pixelsAt = { index -> if (index == 0) dark else bright }
        )

        assertEquals("GIF89a", String(gif, 0, 6, Charsets.US_ASCII))
        val maxChannel = paletteMaxChannel(gif)
        assertTrue("bright frame must contribute to the palette, got $maxChannel", maxChannel > 200)
    }

    @Test
    fun transparencyIsReservedAtIndexZero() {
        val w = 16
        val h = 16
        val half = IntArray(w * h) { i ->
            if (i % 2 == 0) 0x00000000 else (0xFF shl 24) or (200 shl 16) or (60 shl 8) or 40
        }

        val gif = GifEncoder.encodeStreaming(
            width = w,
            height = h,
            frameCount = 1,
            durationAt = { 100 },
            pixelsAt = { half }
        )

        assertEquals("GIF89a", String(gif, 0, 6, Charsets.US_ASCII))
        // Index 0 must stay black so it can serve as the transparent entry.
        assertEquals(0, gif[13].toInt() and 0xFF)
        assertEquals(0, gif[14].toInt() and 0xFF)
        assertEquals(0, gif[15].toInt() and 0xFF)
    }
}
