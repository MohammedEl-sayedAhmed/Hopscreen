package io.github.mohammedelsayedahmed.hopscreen.video

/**
 * Where the parts of the car status page go on one car screen. All values are in dp.
 *
 * A wide screen has two halves that share their text rows: the clock in the first half, the title
 * and what to do in the second. A tall or squarish screen puts the clock above the title. The
 * page takes the arrangement that needs less shrink. [scale] is that shrink: 1 on all known car
 * screens, less on a smaller one, and never more than 1.
 *
 * The horizontal values count from the start edge: the left edge in English, the right edge in
 * Arabic. The choice depends on the screen only, not on the text, so a state change moves nothing.
 */
data class CarStatusLayout(
    val tall: Boolean,
    val scale: Float,
    /** Free space at both sides. */
    val side: Float,
    val nameBaseline: Float,
    val clockSize: Float,
    val clockBaseline: Float,
    val dateBaseline: Float,
    /** The widest that the clock and the date may be. */
    val clockRoom: Float,
    /** Where the title, the line under it, the button and the drawing start. */
    val titleStart: Float,
    val titleBaseline: Float,
    /** The widest that the title may be. */
    val titleRoom: Float,
    val drawingHeight: Float,
) {
    val leadBaseline get() = titleBaseline + LEAD_BELOW * scale

    /** The top of the moving line, and of the button's outline. */
    val actionTop get() = titleBaseline + ACTION_BELOW * scale
    val drawingTop get() = titleBaseline + DRAWING_BELOW * scale

    companion object {
        /** Capital letters and digits are this high in the phone's standard font, in parts of the text size. */
        const val CAPS = 0.711f

        const val TITLE = 30f
        const val TITLE_LINE = 36f
        const val TEXT = 22.5f
        const val TEXT_LINE = 30f
        const val NAME = 21f
        const val DRAWING_WIDTH = 294f

        // Distances from the title's baseline.
        private const val LEAD_BELOW = 33f
        private const val ACTION_BELOW = 24f
        private const val DRAWING_BELOW = 63f

        private const val NAME_BASELINE = 62.4f
        private const val NAME_BOTTOM = 69f
        private const val DATE_BELOW_CLOCK = 46f

        // The page is drawn for 1322 x 541 dp (1760 x 720 px). A narrower screen first gets less side
        // space and a smaller clock. From MIN_WIDE_WIDTH down, everything shrinks.
        private const val FULL_WIDTH = 1322f
        private const val FULL_HEIGHT = 541f
        private const val MIN_WIDE_WIDTH = 880f
        private const val MIN_WIDE_HEIGHT = 440f
        private const val SIDE = 72f
        private const val CLOCK = 144f
        private const val SECOND_HALF = 0.5545f
        private const val WIDE_TITLE_BASELINE = 183.3f
        private const val WIDE_DRAWING = 156f

        /** Room for the longest title in one line, with a little to spare. */
        private const val TITLE_WIDTH = 457f
        private const val BETWEEN_HALVES = 24f

        // The tall page: the free height goes above the clock, between the two blocks, and below.
        private const val TALL_SIDE = 40f
        private const val MIN_TALL_WIDTH = 540f
        private const val MIN_TALL_HEIGHT = 625f
        private const val TALL_DRAWING = 198f
        private const val DATE_BOTTOM_BELOW_CLOCK = 55f
        private const val FREE_ABOVE_CLOCK = 0.36f
        private const val FREE_ABOVE_TITLE = 0.22f

        fun of(widthDp: Float, heightDp: Float): CarStatusLayout {
            // A size that is not known yet: the reference screen.
            if (widthDp <= 0f || heightDp <= 0f) return wide(FULL_WIDTH, FULL_HEIGHT, 1f)
            val wideFit = minOf(widthDp / MIN_WIDE_WIDTH, heightDp / MIN_WIDE_HEIGHT, 1f)
            val tallFit = minOf(widthDp / MIN_TALL_WIDTH, heightDp / MIN_TALL_HEIGHT, 1f)
            val tall = if (tallFit == wideFit) heightDp >= widthDp else tallFit > wideFit
            val scale = if (tall) tallFit else wideFit
            // The page is laid out on the screen as if it had room for full size, then shrunk.
            return if (tall) tall(widthDp / scale, heightDp / scale, scale) else wide(widthDp / scale, heightDp / scale, scale)
        }

        private fun wide(w: Float, h: Float, scale: Float): CarStatusLayout {
            val narrower = (FULL_WIDTH - w).coerceAtLeast(0f) / 15f
            val side = SIDE - narrower
            val clock = CLOCK - narrower
            val start = minOf(w * SECOND_HALF, w - side - TITLE_WIDTH)
            val title = WIDE_TITLE_BASELINE + (h - FULL_HEIGHT) / 2
            // The digits and the title's capital letters have the same top.
            val clockBaseline = title + (clock - TITLE) * CAPS
            return shrunk(
                tall = false, scale, side, clock, clockBaseline, start - side - BETWEEN_HALVES,
                start, title, w - start - side, WIDE_DRAWING,
            )
        }

        private fun tall(w: Float, h: Float, scale: Float): CarStatusLayout {
            val digits = CLOCK * CAPS
            val instruction = TITLE * CAPS + DRAWING_BELOW + TALL_DRAWING
            val free = h - NAME_BOTTOM - digits - DATE_BOTTOM_BELOW_CLOCK - instruction
            val clockBaseline = NAME_BOTTOM + free * FREE_ABOVE_CLOCK + digits
            val title = clockBaseline + DATE_BOTTOM_BELOW_CLOCK + free * FREE_ABOVE_TITLE + TITLE * CAPS
            val room = w - 2 * TALL_SIDE
            return shrunk(tall = true, scale, TALL_SIDE, CLOCK, clockBaseline, room, TALL_SIDE, title, room, TALL_DRAWING)
        }

        private fun shrunk(
            tall: Boolean, scale: Float, side: Float, clock: Float, clockBaseline: Float, clockRoom: Float,
            titleStart: Float, titleBaseline: Float, titleRoom: Float, drawing: Float,
        ) = CarStatusLayout(
            tall = tall,
            scale = scale,
            side = side * scale,
            nameBaseline = NAME_BASELINE * scale,
            clockSize = clock * scale,
            clockBaseline = clockBaseline * scale,
            dateBaseline = (clockBaseline + DATE_BELOW_CLOCK) * scale,
            clockRoom = clockRoom * scale,
            titleStart = titleStart * scale,
            titleBaseline = titleBaseline * scale,
            titleRoom = titleRoom * scale,
            drawingHeight = drawing * scale,
        )
    }
}
