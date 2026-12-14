package com.voxnib.studio.storage

import java.io.ByteArrayOutputStream

/**
 * Pure-Kotlin GIF89a animated GIF encoder for ARGB (0xAARRGGBB) rendered frames.
 *
 * Palette construction is median-cut over an exact-colour histogram gathered from
 * every frame.
 *
 * This previously used the first N distinct colours in scan order, which starves the
 * highlights on top-heavy scenes: a night render's large, near-uniform sky exhausts
 * all 255 slots before the scan reaches the lamps or lit walls, so the output
 * collapses to dark reds and navy. Median cut spends slots proportionally and always
 * keeps the full colour range.
 *
 * The histogram is keyed on exact RGB, not on a coarse colour cube: the night sky
 * spans only a few units per channel, and bucketing it (e.g. 3-3-2) would merge the
 * whole gradient into one or two colours and reintroduce hard bands.
 */
object GifEncoder {

    fun encodeStreaming(
        width: Int,
        height: Int,
        frameCount: Int,
        durationAt: (Int) -> Int,
        pixelsAt: (Int) -> IntArray
    ): ByteArray {
        require(width > 0 && height > 0) { "Invalid GIF dimensions" }
        require(frameCount > 0) { "At least one frame is required" }

        // Exact-colour histogram over all frames, so colours only present in later
        // frames (or in rare bright pixels) survive into the palette.
        val histogram = HashMap<Int, Int>(1 shl 16)
        for (fi in 0 until frameCount) {
            for (argb in pixelsAt(fi)) {
                if (((argb ushr 24) and 0xFF) < 128) continue
                val rgb = argb and 0xFFFFFF
                histogram[rgb] = (histogram[rgb] ?: 0) + 1
            }
        }

        // Index 0 stays reserved for transparency; entries 1..255 are quantised colours.
        val paletteRgb = IntArray(256)
        val usedColors = medianCut(histogram, 255, paletteRgb) + 1

        val out = ByteArrayOutputStream()
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))

        writeShortLE(out, width)
        writeShortLE(out, height)
        out.write(0xF7)
        out.write(0)
        out.write(0)

        for (i in 0 until 256) {
            val rgb = paletteRgb[i]
            out.write((rgb ushr 16) and 0xFF)
            out.write((rgb ushr 8) and 0xFF)
            out.write(rgb and 0xFF)
        }

        if (frameCount > 1) {
            out.write(0x21)
            out.write(0xFF)
            out.write(11)
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(3)
            out.write(1)
            writeShortLE(out, 0)
            out.write(0)
        }

        val indexCache = HashMap<Int, Byte>(1 shl 15)
        val indexedBuf = ByteArray(width * height)

        for (fi in 0 until frameCount) {
            val argbPixels = pixelsAt(fi)
            for (i in indexedBuf.indices) {
                indexedBuf[i] = nearestIndex(argbPixels[i], paletteRgb, usedColors, indexCache)
            }

            val delayCs = (durationAt(fi) / 10).coerceAtLeast(2)
            out.write(0x21)
            out.write(0xF9)
            out.write(4)
            out.write(0x09)
            writeShortLE(out, delayCs)
            out.write(0)
            out.write(0)

            out.write(0x2C)
            writeShortLE(out, 0)
            writeShortLE(out, 0)
            writeShortLE(out, width)
            writeShortLE(out, height)
            out.write(0)

            writeLzwImage(out, indexedBuf, minCodeSize = 8)
        }

        out.write(0x3B)
        return out.toByteArray()
    }

    /** Nearest palette entry for an ARGB pixel, memoised per exact RGB value. */
    private fun nearestIndex(
        argb: Int,
        palette: IntArray,
        usedColors: Int,
        cache: HashMap<Int, Byte>
    ): Byte {
        if (((argb ushr 24) and 0xFF) < 128) return 0
        val rgb = argb and 0xFFFFFF
        cache[rgb]?.let { return it }

        val r = (rgb ushr 16) and 0xFF
        val g = (rgb ushr 8) and 0xFF
        val b = rgb and 0xFF
        var bestIdx = 1
        var bestDist = Int.MAX_VALUE
        for (i in 1 until usedColors) {
            val p = palette[i]
            val dr = r - ((p ushr 16) and 0xFF)
            val dg = g - ((p ushr 8) and 0xFF)
            val db = b - (p and 0xFF)
            val dist = dr * dr + dg * dg + db * db
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
                if (dist == 0) break
            }
        }
        val result = bestIdx.toByte()
        if (cache.size < 200_000) cache[rgb] = result
        return result
    }

    /**
     * Median-cut over the exact-colour histogram. Writes RGB values into [palette] at
     * indices 1..[maxColors] and returns how many entries were written.
     */
    private fun medianCut(
        histogram: HashMap<Int, Int>,
        maxColors: Int,
        palette: IntArray
    ): Int {
        if (histogram.isEmpty()) {
            palette[1] = 0
            return 1
        }

        val n = histogram.size
        val colors = IntArray(n)
        val weights = IntArray(n)
        var k = 0
        for ((rgb, count) in histogram) {
            colors[k] = rgb
            weights[k] = count
            k++
        }

        if (n <= maxColors) {
            for (i in 0 until n) palette[i + 1] = colors[i]
            return n
        }

        // `order` is permuted in place; each box owns a contiguous [lo, hi) slice of it.
        val order = IntArray(n) { it }
        val lo = ArrayList<Int>(maxColors)
        val hi = ArrayList<Int>(maxColors)
        lo.add(0)
        hi.add(n)

        fun channel(index: Int, ch: Int): Int = when (ch) {
            0 -> (colors[index] ushr 16) and 0xFF
            1 -> (colors[index] ushr 8) and 0xFF
            else -> colors[index] and 0xFF
        }

        while (lo.size < maxColors) {
            var target = -1
            var bestWeight = -1
            var bestCh = 0
            for (b in lo.indices) {
                if (hi[b] - lo[b] < 2) continue
                var ch = 0
                var widest = -1
                for (c in 0..2) {
                    var mn = 255
                    var mx = 0
                    for (i in lo[b] until hi[b]) {
                        val v = channel(order[i], c)
                        if (v < mn) mn = v
                        if (v > mx) mx = v
                    }
                    if (mx - mn > widest) {
                        widest = mx - mn
                        ch = c
                    }
                }
                if (widest <= 0) continue
                var w = 0L
                for (i in lo[b] until hi[b]) w += weights[order[i]]
                if (w > bestWeight) {
                    bestWeight = w.toInt()
                    target = b
                    bestCh = ch
                }
            }
            if (target < 0) break

            val from = lo[target]
            val to = hi[target]
            val slice = order.copyOfRange(from, to).sortedBy { channel(it, bestCh) }
            for (i in slice.indices) order[from + i] = slice[i]

            var total = 0L
            for (i in from until to) total += weights[order[i]]
            var acc = 0L
            var splitAt = (to - from) / 2
            for (i in from until to) {
                acc += weights[order[i]]
                if (acc * 2 >= total) {
                    splitAt = i - from + 1
                    break
                }
            }
            splitAt = splitAt.coerceIn(1, to - from - 1)

            val mid = from + splitAt
            hi[target] = mid
            lo.add(mid)
            hi.add(to)
        }

        var idx = 1
        for (b in lo.indices) {
            var cr = 0L
            var cg = 0L
            var cb = 0L
            var cw = 0L
            for (i in lo[b] until hi[b]) {
                val c = colors[order[i]]
                val w = weights[order[i]].toLong()
                cr += ((c ushr 16) and 0xFF) * w
                cg += ((c ushr 8) and 0xFF) * w
                cb += (c and 0xFF) * w
                cw += w
            }
            if (cw <= 0L) continue
            val r = (cr / cw).toInt().coerceIn(0, 255)
            val g = (cg / cw).toInt().coerceIn(0, 255)
            val bb = (cb / cw).toInt().coerceIn(0, 255)
            palette[idx++] = (r shl 16) or (g shl 8) or bb
            if (idx > maxColors) break
        }
        return (idx - 1).coerceAtLeast(1)
    }

    private fun writeLzwImage(out: ByteArrayOutputStream, pixels: ByteArray, minCodeSize: Int) {
        out.write(minCodeSize)

        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        val maxTableSize = 4096

        val subBlock = ByteArray(255)
        var subBlockLen = 0
        var bitBuf = 0
        var bitCount = 0

        fun flushSubBlock() {
            if (subBlockLen > 0) {
                out.write(subBlockLen)
                out.write(subBlock, 0, subBlockLen)
                subBlockLen = 0
            }
        }

        fun emitBits(code: Int, width: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += width
            while (bitCount >= 8) {
                subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
                if (subBlockLen == 255) flushSubBlock()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        val dictKeys = IntArray(8192) { -1 }
        val dictVals = IntArray(8192)
        var nextCode = eoiCode + 1
        var codeBits = minCodeSize + 1

        fun resetDict() {
            dictKeys.fill(-1)
            nextCode = eoiCode + 1
            codeBits = minCodeSize + 1
        }

        fun lookup(prefix: Int, suffix: Int): Int {
            val key = (prefix shl 8) or suffix
            var slot = (key * 0x9E37) and 8191
            while (dictKeys[slot] != -1) {
                if (dictKeys[slot] == key) return dictVals[slot]
                slot = (slot + 1) and 8191
            }
            return -1
        }

        fun insert(prefix: Int, suffix: Int, code: Int) {
            val key = (prefix shl 8) or suffix
            var slot = (key * 0x9E37) and 8191
            while (dictKeys[slot] != -1) {
                slot = (slot + 1) and 8191
            }
            dictKeys[slot] = key
            dictVals[slot] = code
        }

        emitBits(clearCode, codeBits)
        var curPrefix = pixels[0].toInt() and 0xFF

        for (i in 1 until pixels.size) {
            val sym = pixels[i].toInt() and 0xFF
            val existing = lookup(curPrefix, sym)
            if (existing != -1) {
                curPrefix = existing
            } else {
                emitBits(curPrefix, codeBits)
                if (nextCode < maxTableSize) {
                    insert(curPrefix, sym, nextCode)
                    if (nextCode == (1 shl codeBits) && codeBits < 12) {
                        codeBits++
                    }
                    nextCode++
                } else {
                    emitBits(clearCode, codeBits)
                    resetDict()
                }
                curPrefix = sym
            }
        }

        emitBits(curPrefix, codeBits)
        emitBits(eoiCode, codeBits)

        if (bitCount > 0) {
            subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
        }
        flushSubBlock()
        out.write(0)
    }

    private fun writeShortLE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
