package com.sadaqah.kiosk.ui

/**
 * @notice Shrinks a logo to its on-screen size with an area-average (box) filter.
 * @dev The GPU draws a bitmap with plain 2-tap bilinear filtering and no mipmaps,
 *  so a 1589 px logo drawn ~5x smaller only samples one in five source pixels and
 *  its edges come out stepped. Averaging every source pixel under each output
 *  pixel here, once per draw size, gives the GPU a bitmap it barely has to scale.
 *  Colours are averaged premultiplied by alpha, so a white logo's soft edges stay
 *  white instead of darkening toward the transparent pixels around them.
 */
object LogoDownscale {

    /** @return ARGB pixels of a [dstW] x [dstH] image; each covers its exact share of [src]. */
    fun areaAverage(src: IntArray, srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
        require(src.size == srcW * srcH && dstW in 1..srcW && dstH in 1..srcH)
        // Four premultiplied planes, resampled along x, then along y.
        val planes = Array(4) { FloatArray(srcW * srcH) }
        for (i in src.indices) {
            val c = src[i]
            val a = ((c ushr 24) and 0xFF) / 255f
            planes[0][i] = a
            planes[1][i] = ((c shr 16) and 0xFF) * a
            planes[2][i] = ((c shr 8) and 0xFF) * a
            planes[3][i] = (c and 0xFF) * a
        }
        val wx = weights(srcW, dstW)
        val wy = weights(srcH, dstH)
        val out = IntArray(dstW * dstH)
        val rowsX = Array(4) { FloatArray(dstW * srcH) }
        for (p in 0 until 4) for (y in 0 until srcH) resampleLine(planes[p], y * srcW, 1, rowsX[p], y * dstW, 1, wx)
        val done = Array(4) { FloatArray(dstW * dstH) }
        for (p in 0 until 4) for (x in 0 until dstW) resampleLine(rowsX[p], x, dstW, done[p], x, dstW, wy)
        for (i in out.indices) {
            val a = done[0][i]
            if (a <= 0f) continue
            fun ch(v: Float) = (v / a).let { Math.round(it).coerceIn(0, 255) }
            out[i] = (Math.round(a * 255f).coerceIn(0, 255) shl 24) or
                (ch(done[1][i]) shl 16) or (ch(done[2][i]) shl 8) or ch(done[3][i])
        }
        return out
    }

    /** @return the largest size with the source's aspect ratio inside the box, never larger than the source. */
    fun fitSize(srcW: Int, srcH: Int, boxW: Int, boxH: Int): Pair<Int, Int> {
        val s = minOf(boxW.toDouble() / srcW, boxH.toDouble() / srcH, 1.0)
        return maxOf(1, Math.round(srcW * s).toInt()) to maxOf(1, Math.round(srcH * s).toInt())
    }

    /** Per output index: (first source index, overlap weights normalised to sum 1). */
    private class Span(val start: Int, val w: FloatArray)

    private fun weights(n: Int, m: Int): Array<Span> {
        val scale = n.toDouble() / m
        return Array(m) { j ->
            val lo = j * scale
            val hi = (j + 1) * scale
            val first = lo.toInt()
            val last = minOf(n - 1, kotlin.math.ceil(hi).toInt() - 1)
            val w = FloatArray(last - first + 1) { k ->
                val i = first + k
                ((minOf(hi, i + 1.0) - maxOf(lo, i.toDouble())) / scale).toFloat()
            }
            Span(first, w)
        }
    }

    private fun resampleLine(
        src: FloatArray, srcOff: Int, srcStep: Int,
        dst: FloatArray, dstOff: Int, dstStep: Int,
        spans: Array<Span>,
    ) {
        for (j in spans.indices) {
            val s = spans[j]
            var acc = 0f
            for (k in s.w.indices) acc += src[srcOff + (s.start + k) * srcStep] * s.w[k]
            dst[dstOff + j * dstStep] = acc
        }
    }
}
