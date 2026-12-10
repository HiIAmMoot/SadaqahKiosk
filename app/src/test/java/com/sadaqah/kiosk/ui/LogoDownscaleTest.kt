package com.sadaqah.kiosk.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogoDownscaleTest {
    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
    private fun alpha(c: Int) = (c ushr 24) and 0xFF
    private fun red(c: Int) = (c shr 16) and 0xFF

    /** 1-px black/white stripes: any single-sample filter returns pure black or white. */
    private fun stripes(w: Int, h: Int) = IntArray(w * h) { i ->
        if ((i % w) % 2 == 0) argb(255, 255, 255, 255) else argb(255, 0, 0, 0)
    }

    @Test
    fun `fine detail averages to grey instead of aliasing to black or white`() {
        val out = LogoDownscale.areaAverage(stripes(1600, 10), 1600, 10, 320, 2)
        assertEquals(320 * 2, out.size)
        out.forEach { assertTrue("got ${red(it)}", red(it) in 90..165) }
    }

    @Test
    fun `partly transparent white edge stays white, only alpha softens`() {
        val w = 1000
        val src = IntArray(w * 4) { i ->
            if ((i % w) % 2 == 0) argb(255, 255, 255, 255) else argb(0, 0, 0, 0)
        }
        val out = LogoDownscale.areaAverage(src, w, 4, 200, 1)
        out.forEach {
            assertTrue("alpha ${alpha(it)}", alpha(it) in 90..165)
            assertEquals(255, red(it))
        }
    }

    @Test
    fun `uniform colour is kept exactly`() {
        val c = argb(255, 22, 30, 62)
        val out = LogoDownscale.areaAverage(IntArray(97 * 31) { c }, 97, 31, 13, 5)
        out.forEach { assertEquals(c, it) }
    }

    @Test
    fun `non-integer ratio still covers every source pixel once`() {
        // 7 -> 3: a lone white pixel at the far right must still show up.
        val src = IntArray(7) { if (it == 6) argb(255, 255, 255, 255) else argb(255, 0, 0, 0) }
        val out = LogoDownscale.areaAverage(src, 7, 1, 3, 1)
        assertTrue(red(out[2]) > 0)
        assertEquals(0, red(out[0]))
    }

    @Test
    fun `fit keeps the aspect ratio inside the box`() {
        assertEquals(360 to 142, LogoDownscale.fitSize(1589, 626, 360, 360))
        assertEquals(142 to 360, LogoDownscale.fitSize(626, 1589, 360, 360))
    }

    @Test
    fun `fit never upscales`() {
        assertEquals(200 to 100, LogoDownscale.fitSize(200, 100, 360, 360))
    }
}
