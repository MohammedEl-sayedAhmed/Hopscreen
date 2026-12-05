package io.github.mohammedelsayedahmed.hopscreen.video

/**
 * How the car status pages are laid out on one car screen.
 *
 * A wide screen puts the menu path in one row. A tall or squarish screen stacks it, so the
 * chips never run wider than the screen. [scale] shrinks every size on a screen smaller than
 * the one the pages are drawn for. It never grows them.
 *
 * Wide: drawn for 1100 x 540 dp. Portrait: drawn for 540 dp wide. The tallest portrait page
 * (Not responding: ring 112, title 2 x 54, lead 34, three chips and two arrows, gaps) is about
 * 584 dp high, plus 74 dp under it for the footer. 670 dp keeps 12 dp spare for a taller font.
 * The height fit also keeps [EDGE_DP] free above the page and below the footer.
 * The choice depends on the screen only, not on the text, so a longer text changes no layout.
 */
data class CarStatusLayout(val portrait: Boolean, val scale: Float) {

    companion object {
        /** A screen at least this much wider than it is tall gets the wide layout. */
        const val WIDE_MIN_ASPECT = 1.5f
        const val MIN_SCALE = 0.5f

        /** Free space kept above the page and below the footer, at least, before the scale. */
        const val EDGE_DP = 24f
        const val PORTRAIT_CONTENT_DP = 670f

        private const val WIDE_WIDTH_DP = 1100f
        private const val WIDE_HEIGHT_DP = 540f
        private const val PORTRAIT_WIDTH_DP = 540f

        fun of(widthDp: Float, heightDp: Float): CarStatusLayout {
            if (widthDp <= 0f || heightDp <= 0f) return CarStatusLayout(portrait = true, scale = 1f)
            val portrait = widthDp < heightDp * WIDE_MIN_ASPECT
            val fit = if (portrait) {
                minOf(widthDp / PORTRAIT_WIDTH_DP, (heightDp - 2 * EDGE_DP) / PORTRAIT_CONTENT_DP)
            } else {
                minOf(widthDp / WIDE_WIDTH_DP, heightDp / WIDE_HEIGHT_DP)
            }
            return CarStatusLayout(portrait, fit.coerceIn(MIN_SCALE, 1f))
        }
    }
}
