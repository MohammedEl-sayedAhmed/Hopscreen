package io.github.mohammedelsayedahmed.hopscreen.carui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The colours of the music card for one cover, as ARGB (build sheet, "Colours from the song cover").
 *
 * The limits of the sheet: the main text, [text2] and [accent] on [tint], and [onAccent] on [accent], have a contrast
 * of at least 4.5:1. [accent] on [track] has at least 3:1.
 */
internal data class CoverColors(val tint: Int, val accent: Int, val onAccent: Int, val track: Int, val text2: Int) {

    /** How light (WCAG luminance) and how strong (a part of the cover's own saturation) one colour is. */
    private class Tone(val luminance: Double, val saturation: Double)

    companion object {
        // The lightness of each colour is fixed, and only the hue and the strength come from the cover. So the
        // contrast does not depend on the cover. The values are the ones of the sheet's example. From them:
        // day: text 14.5, text2 6.5, accent 6.0, on-accent 7.8, line 4.1. Night: text 12.4, text2 7.4, accent 8.2,
        // on-accent 9.4, line 4.7.
        private val DAY_TINT = Tone(0.76, 0.30)
        private val DAY_ACCENT = Tone(0.085, 0.75)
        private val DAY_TRACK = Tone(0.50, 0.22)
        private val DAY_TEXT2 = Tone(0.075, 0.18)
        private val NIGHT_TINT = Tone(0.027, 0.35)
        private val NIGHT_ACCENT = Tone(0.58, 0.47)
        private val NIGHT_ON_ACCENT = Tone(0.017, 0.55)
        private val NIGHT_TRACK = Tone(0.085, 0.24)
        private val NIGHT_TEXT2 = Tone(0.52, 0.19)
        private const val WHITE = 0xFFFFFFFF.toInt()

        /** A cover with this saturation or more gives the full strength. The example cover has it. */
        private const val FULL_SATURATION = 0.7

        /** A colour on less of the cover than this gives a weaker tint: a small logo must not colour the card. */
        private const val FULL_SHARE = 0.1

        // A pixel counts as coloured from CHROMA_FROM (of 1) and counts fully from CHROMA_FULL. Nearly grey, black
        // and white pixels have no hue that an eye can see.
        private const val CHROMA_FROM = 0.04
        private const val CHROMA_FULL = 0.16
        private const val BUCKETS = 36

        /**
         * The colours for a cover with these ARGB [pixels], for the day or the [night] look. A few thousand pixels
         * are enough: the caller makes the picture small first. A cover without a colour gives greys.
         */
        fun from(pixels: IntArray, night: Boolean): CoverColors {
            val (hue, strength) = mainColour(pixels)
            fun make(tone: Tone) = colour(hue, tone.saturation * strength, tone.luminance)
            return if (night) {
                CoverColors(make(NIGHT_TINT), make(NIGHT_ACCENT), make(NIGHT_ON_ACCENT), make(NIGHT_TRACK), make(NIGHT_TEXT2))
            } else {
                CoverColors(make(DAY_TINT), make(DAY_ACCENT), WHITE, make(DAY_TRACK), make(DAY_TEXT2))
            }
        }

        /**
         * The hue (0 to 1) that covers the largest area, and its strength from 0 (grey) to 1. The area counts and
         * not the brightness: a small bright part must not win against the ground of the picture.
         */
        private fun mainColour(pixels: IntArray): Pair<Double, Double> {
            val weight = DoubleArray(BUCKETS)
            val x = DoubleArray(BUCKETS)
            val y = DoubleArray(BUCKETS)
            val saturation = DoubleArray(BUCKETS)
            var seen = 0
            for (pixel in pixels) {
                if (pixel ushr 24 < 128) continue
                seen++
                val r = pixel shr 16 and 0xFF
                val g = pixel shr 8 and 0xFF
                val b = pixel and 0xFF
                val high = maxOf(r, g, b)
                val low = minOf(r, g, b)
                val chroma = high - low
                val w = ((chroma / 255.0 - CHROMA_FROM) / (CHROMA_FULL - CHROMA_FROM)).coerceAtMost(1.0)
                if (w <= 0) continue
                val sixth = when (high) {
                    r -> ((g - b).toDouble() / chroma + 6) % 6
                    g -> (b - r).toDouble() / chroma + 2
                    else -> (r - g).toDouble() / chroma + 4
                }
                val hue = sixth / 6
                val bucket = (hue * BUCKETS).toInt() % BUCKETS
                weight[bucket] += w
                x[bucket] += w * cos(hue * 2 * PI)
                y[bucket] += w * sin(hue * 2 * PI)
                saturation[bucket] += w * chroma / (255 - abs(high + low - 255))
            }
            // A colour often lies on the border of two buckets, so each bucket counts with its neighbours.
            fun around(values: DoubleArray, i: Int) = values[(i + BUCKETS - 1) % BUCKETS] + values[i] + values[(i + 1) % BUCKETS]
            val best = (0 until BUCKETS).maxByOrNull { around(weight, it) } ?: 0
            val area = around(weight, best)
            if (area <= 0) return 0.0 to 0.0
            val hue = (atan2(around(y, best), around(x, best)) / (2 * PI) + 1) % 1
            val strength = (around(saturation, best) / area / FULL_SATURATION).coerceAtMost(1.0) *
                (area / seen / FULL_SHARE).coerceAtMost(1.0)
            return hue to strength
        }

        /** The colour with this [hue] and [saturation] (HSL, 0 to 1) that has the WCAG [luminance]. */
        private fun colour(hue: Double, saturation: Double, luminance: Double): Int {
            // The luminance grows with the lightness, so halving finds it.
            var low = 0.0
            var high = 1.0
            repeat(24) {
                val middle = (low + high) / 2
                if (luminance(hsl(hue, saturation, middle)) < luminance) low = middle else high = middle
            }
            return hsl(hue, saturation, (low + high) / 2)
        }

        private fun hsl(hue: Double, saturation: Double, lightness: Double): Int {
            val chroma = (1 - abs(2 * lightness - 1)) * saturation
            val floor = lightness - chroma / 2
            fun channel(offset: Double): Int {
                val k = (offset + hue * 6) % 6
                val part = (minOf(k, 4 - k)).coerceIn(0.0, 1.0)
                return ((floor + chroma * part) * 255).roundToInt().coerceIn(0, 255)
            }
            // Red is strongest at hue 0, green at 1/3 and blue at 2/3.
            return (0xFF shl 24) or (channel(2.0) shl 16) or (channel(0.0) shl 8) or channel(4.0)
        }

        /** The relative luminance of WCAG 2, from 0 (black) to 1 (white). */
        internal fun luminance(argb: Int): Double {
            fun channel(shift: Int): Double {
                val c = (argb shr shift and 0xFF) / 255.0
                return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
            }
            return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
        }
    }
}

/** The colours of one cover for both looks; null for a cover whose pixels cannot be read. */
internal class CoverLooks(val day: CoverColors, val night: CoverColors) {
    fun of(night: Boolean) = if (night) this.night else day
}

/**
 * Works out the colours once for each cover. It keeps the present and the previous cover and no more: a driver who
 * goes back one song gets the colours at once, and an old picture does not stay in memory. One thread at a time.
 */
internal class CoverLooksCache<Cover : Any>(private val pixels: (Cover) -> IntArray?) {
    private var present: Pair<Cover, CoverLooks?>? = null
    private var previous: Pair<Cover, CoverLooks?>? = null

    fun get(cover: Cover): CoverLooks? {
        present?.let { if (it.first === cover) return it.second }
        val known = previous?.takeIf { it.first === cover }
        val looks = if (known != null) known.second else pixels(cover)?.let { CoverLooks(CoverColors.from(it, night = false), CoverColors.from(it, night = true)) }
        previous = present
        present = cover to looks
        return looks
    }

    /** Forgets both covers, when no song is left. */
    fun clear() {
        present = null
        previous = null
    }
}
