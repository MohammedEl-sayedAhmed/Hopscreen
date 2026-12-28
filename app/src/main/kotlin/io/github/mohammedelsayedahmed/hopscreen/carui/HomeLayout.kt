package io.github.mohammedelsayedahmed.hopscreen.carui

/** A place on the screen, in units from its top left corner. */
internal data class Place(val x: Float, val y: Float, val width: Float, val height: Float) {
    val right get() = x + width
    val bottom get() = y + height
}

/** Where the cards of Home stand. Arabic mirrors them. The bar stays at the left in every language. */
internal class HomeLayout(units: CarUnits, private val rtl: Boolean) {
    private val end = units.width - EDGE

    /** The start guide has this place too. */
    val music = place(BAR + EDGE, TOP, units.pick(700f, 440f), 680f)

    private val second = BAR + EDGE + units.pick(700f, 440f) + GAP
    private val small = units.pick(190f, 150f)

    val clock = place(second, TOP, end - second, 360f)

    /** For speed and trip. Before Android Auto runs, the music buttons stand here. */
    val drive = place(second, LOWER, end - small - GAP - second, 300f)
    val allApps = place(end - small, LOWER, small, 140f)
    val settings = place(end - small, LOWER + 140f + GAP, small, 140f)

    /** [x] counts from the start edge of the space beside the bar. */
    private fun place(x: Float, y: Float, width: Float, height: Float) =
        Place(if (rtl) BAR + EDGE + end - x - width else x, y, width, height)

    companion object {
        /** The width of our bar. */
        const val BAR = 120f
        private const val EDGE = 20f
        private const val GAP = 20f
        private const val TOP = 20f
        private const val LOWER = 400f

        /** Android Auto's picture stands where the cards of Home stand. It never mirrors, because our bar covers its own bar. */
        fun androidAuto(units: CarUnits) = Place(BAR + EDGE, TOP, units.width - BAR - 2 * EDGE, CarUnits.HEIGHT - 2 * TOP)
    }
}
