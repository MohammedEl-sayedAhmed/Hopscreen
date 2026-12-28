package io.github.mohammedelsayedahmed.hopscreen.carui

import java.util.Random
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #251: the colours of the music card pass the limits of the build sheet for every cover. All covers are made up. */
class CoverColorsTest {
    // The token "text" of the build sheet.
    private val textDay = 0xFF111214.toInt()
    private val textNight = 0xFFF4F4F5.toInt()

    /** WCAG 2 relative luminance, written again here so the test does not trust the code's own formula. */
    private fun luminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val c = (argb shr shift and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** Hue in degrees, saturation and lightness from 0 to 1. */
    private fun hsl(h: Int, s: Double, l: Double): Int {
        val c = (1 - abs(2 * l - 1)) * s
        val x = c * (1 - abs(h / 60.0 % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when (h / 60) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        fun to(v: Double) = Math.round((v + m) * 255).toInt()
        return rgb(to(r), to(g), to(b))
    }

    private fun hueOf(argb: Int): Double {
        val r = argb shr 16 and 0xFF
        val g = argb shr 8 and 0xFF
        val b = argb and 0xFF
        val hi = maxOf(r, g, b)
        val d = (hi - minOf(r, g, b)).toDouble()
        if (d == 0.0) return Double.NaN
        val h = when (hi) {
            r -> (g - b) / d % 6
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        return (h * 60 + 360) % 360
    }

    private fun hueDistance(a: Double, b: Double) = abs((a - b + 540) % 360 - 180)

    private fun isGrey(argb: Int) = (argb shr 16 and 0xFF) == (argb shr 8 and 0xFF) && (argb shr 8 and 0xFF) == (argb and 0xFF)

    private fun plain(colour: Int) = IntArray(SIDE * SIDE) { colour }

    /** [share] of the picture has [a], the rest has [b]. */
    private fun twoColours(a: Int, b: Int, share: Double) = IntArray(SIDE * SIDE) { if (it < SIDE * SIDE * share) a else b }

    /** The cover of the drawings, in rough areas: a teal ground, a yellow fruit, a dark skyline and a small kite. */
    private fun exampleCover() = IntArray(SIDE * SIDE) {
        val x = it % SIDE * 600 / SIDE
        val y = it / SIDE * 600 / SIDE
        val fromFruit = (x - 372) * (x - 372) + (y - 262) * (y - 262)
        when {
            y > 452 -> 0xFF0A3D3A.toInt()
            fromFruit < 150 * 150 -> 0xFFFBE08A.toInt()
            fromFruit < 176 * 176 -> 0xFFF4C63F.toInt()
            x in 60..165 && y in 140..300 -> 0xFFE4694A.toInt()
            else -> 0xFF0F5A54.toInt()
        }
    }

    private fun covers(): Map<String, IntArray> {
        val all = LinkedHashMap<String, IntArray>()
        for (h in 0 until 360 step 10) for (s in listOf(0.15, 0.5, 1.0)) for (l in listOf(0.04, 0.15, 0.3, 0.5, 0.7, 0.85, 0.96)) {
            all["hue $h, saturation $s, lightness $l"] = plain(hsl(h, s, l))
        }
        for (v in 0..255 step 15) all["grey $v"] = plain(rgb(v, v, v))
        all["black"] = plain(rgb(0, 0, 0))
        all["white"] = plain(rgb(255, 255, 255))
        all["clear"] = IntArray(SIDE * SIDE)
        all["empty"] = IntArray(0)
        all["one pixel"] = intArrayOf(rgb(250, 10, 200))
        for (h in 0 until 360 step 30) {
            all["two colours from hue $h"] = twoColours(hsl(h, 1.0, 0.5), hsl((h + 180) % 360, 1.0, 0.5), 0.6)
            all["hue $h on white"] = twoColours(hsl(h, 1.0, 0.5), rgb(255, 255, 255), 0.1)
            all["hue $h on black"] = twoColours(hsl(h, 0.8, 0.6), rgb(0, 0, 0), 0.3)
        }
        for (seed in 1L..20L) {
            val random = Random(seed)
            all["noise $seed"] = IntArray(SIDE * SIDE) { rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }
            all["bright noise $seed"] = IntArray(SIDE * SIDE) { rgb(200 + random.nextInt(56), 200 + random.nextInt(56), 200 + random.nextInt(56)) }
            all["dark noise $seed"] = IntArray(SIDE * SIDE) { rgb(random.nextInt(40), random.nextInt(40), random.nextInt(40)) }
        }
        all["the example"] = exampleCover()
        return all
    }

    @Test
    fun `every text has a contrast of 4_5 and the progress line of 3, by day and by night, for every cover`() {
        val covers = covers()
        assertTrue("many covers: ${covers.size}", covers.size > 800)
        for ((name, pixels) in covers) for (night in listOf(false, true)) {
            val c = CoverColors.from(pixels, night)
            val where = "$name, ${if (night) "night" else "day"}"
            assertTrue("main text on tint, $where", contrast(if (night) textNight else textDay, c.tint) >= 4.5)
            assertTrue("second text on tint, $where", contrast(c.text2, c.tint) >= 4.5)
            assertTrue("accent on tint, $where", contrast(c.accent, c.tint) >= 4.5)
            assertTrue("on-accent on accent, $where", contrast(c.onAccent, c.accent) >= 4.5)
            assertTrue("progress line on its track, $where", contrast(c.accent, c.track) >= 3.0)
            for (colour in listOf(c.tint, c.accent, c.onAccent, c.track, c.text2)) assertEquals("opaque, $where", 0xFF, colour ushr 24)
        }
    }

    @Test
    fun `the tint is very light by day and very dark by night`() {
        for ((name, pixels) in covers()) {
            assertTrue("day, $name", luminance(CoverColors.from(pixels, night = false).tint) > 0.65)
            assertTrue("night, $name", luminance(CoverColors.from(pixels, night = true).tint) < 0.05)
        }
    }

    @Test
    fun `the colours keep the hue of the cover`() {
        for (h in 0 until 360 step 10) for (night in listOf(false, true)) {
            val c = CoverColors.from(plain(hsl(h, 0.8, 0.4)), night)
            for (colour in listOf(c.tint, c.accent, c.track, c.text2)) {
                assertTrue("hue $h gave ${hueOf(colour)}", hueDistance(h.toDouble(), hueOf(colour)) < 12)
            }
        }
    }

    @Test
    fun `a cover without a colour gives greys`() {
        for (cover in listOf(plain(rgb(0, 0, 0)), plain(rgb(255, 255, 255)), plain(rgb(120, 120, 120)), IntArray(0), IntArray(64))) {
            for (night in listOf(false, true)) {
                val c = CoverColors.from(cover, night)
                for (colour in listOf(c.tint, c.accent, c.onAccent, c.track, c.text2)) assertTrue(isGrey(colour))
            }
        }
    }

    @Test
    fun `the colour with the larger area wins, also against a brighter one`() {
        val red = hsl(0, 0.6, 0.3)
        val blue = hsl(240, 1.0, 0.5)
        assertTrue(hueDistance(0.0, hueOf(CoverColors.from(twoColours(red, blue, 0.7), night = false).accent)) < 12)
        assertTrue(hueDistance(240.0, hueOf(CoverColors.from(twoColours(red, blue, 0.3), night = false).accent)) < 12)
    }

    @Test
    fun `the example cover gives colours near the ones of the build sheet`() {
        val day = CoverColors.from(exampleCover(), night = false)
        val night = CoverColors.from(exampleCover(), night = true)
        // The sheet: tint #D6E8E3 and accent #0E5A54 by day, #17302D and #8ED6C9 by night. All are teal.
        for (colour in listOf(day.tint, day.accent, night.tint, night.accent)) {
            assertTrue("teal, not ${hueOf(colour)}", hueOf(colour) in 155.0..190.0)
        }
        assertEquals(luminance(0xFFD6E8E3.toInt()), luminance(day.tint), 0.05)
        assertEquals(luminance(0xFF0E5A54.toInt()), luminance(day.accent), 0.03)
        assertEquals(luminance(0xFF17302D.toInt()), luminance(night.tint), 0.01)
        assertEquals(luminance(0xFF8ED6C9.toInt()), luminance(night.accent), 0.05)
        assertEquals(0xFFFFFFFF.toInt(), day.onAccent)
    }

    @Test
    fun `a small coloured part on a grey cover gives a weaker colour`() {
        fun spread(argb: Int) = maxOf(argb shr 16 and 0xFF, argb shr 8 and 0xFF, argb and 0xFF) - minOf(argb shr 16 and 0xFF, argb shr 8 and 0xFF, argb and 0xFF)
        val full = CoverColors.from(plain(hsl(200, 1.0, 0.5)), night = false).tint
        val little = CoverColors.from(twoColours(hsl(200, 1.0, 0.5), rgb(128, 128, 128), 0.02), night = false).tint
        assertTrue(spread(little) < spread(full))
    }

    @Test
    fun `the colours are worked out once for each cover, and only two covers are kept`() {
        val asked = ArrayList<String>()
        val cache = CoverLooksCache<String> { asked += it; if (it == "broken") null else plain(hsl(120, 0.8, 0.4)) }
        val a = String(charArrayOf('a'))
        val b = String(charArrayOf('b'))
        val c = String(charArrayOf('c'))
        val first = cache.get(a)
        assertEquals(CoverColors.from(plain(hsl(120, 0.8, 0.4)), night = true), first!!.of(night = true))
        assertEquals(CoverColors.from(plain(hsl(120, 0.8, 0.4)), night = false), first.of(night = false))
        assertTrue(cache.get(a) === first)
        cache.get(b)
        assertTrue("back to the previous cover", cache.get(a) === first)
        assertEquals(listOf("a", "b"), asked)
        cache.get(c)
        cache.get(b)
        assertEquals("b was the third cover back", listOf("a", "b", "c", "b"), asked)

        assertEquals(null, cache.get("broken"))
        assertEquals(null, cache.get("broken"))
        assertEquals("a broken cover is read once", 5, asked.size)
        cache.clear()
        cache.get(b)
        assertEquals(6, asked.size)
    }

    private companion object {
        const val SIDE = 32
    }
}
