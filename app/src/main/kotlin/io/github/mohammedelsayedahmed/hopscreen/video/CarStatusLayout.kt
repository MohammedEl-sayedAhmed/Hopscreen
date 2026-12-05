package io.github.mohammedelsayedahmed.hopscreen.video

/**
 * How the car status pages are laid out on one car screen.
 *
 * A wide screen puts the menu path in one row. A tall or squarish screen stacks it, so the
 * chips never run wider than the screen. [scale] shrinks every size on a screen smaller than
 * the one the pages are drawn for (in dp: wide 1100 x 540, portrait 540 x 720). It never
 * grows them. The choice depends on the screen only, not on the text, so a longer text
 * changes no layout.
 */
data class CarStatusLayout(val portrait: Boolean, val scale: Float) {

    companion object {
        /** A screen at least this much wider than it is tall gets the wide layout. */
        const val WIDE_MIN_ASPECT = 1.5f
        const val MIN_SCALE = 0.5f

        private const val WIDE_WIDTH_DP = 1100f
        private const val WIDE_HEIGHT_DP = 540f
        private const val PORTRAIT_WIDTH_DP = 540f
        private const val PORTRAIT_HEIGHT_DP = 720f

        fun of(widthDp: Float, heightDp: Float): CarStatusLayout {
            if (widthDp <= 0f || heightDp <= 0f) return CarStatusLayout(portrait = true, scale = 1f)
            val portrait = widthDp < heightDp * WIDE_MIN_ASPECT
            val fit = if (portrait) {
                minOf(widthDp / PORTRAIT_WIDTH_DP, heightDp / PORTRAIT_HEIGHT_DP)
            } else {
                minOf(widthDp / WIDE_WIDTH_DP, heightDp / WIDE_HEIGHT_DP)
            }
            return CarStatusLayout(portrait, fit.coerceIn(MIN_SCALE, 1f))
        }
    }
}
