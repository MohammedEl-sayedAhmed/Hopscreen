package io.github.mohammedelsayedahmed.hopscreen.ui

/**
 * Text that mixes left-to-right and right-to-left runs (Arabic with English names, versions and
 * hashes). A run of left-to-right text that sits at the end of a right-to-left line takes the
 * direction of the line for its closing punctuation, so `v1.3.0 (9354356)` shows as `v1.3.0 )9354356(`.
 * An isolate makes the run one unit that the surrounding text cannot reorder (AgDR-0016).
 * These functions are pure so a plain unit test can check them.
 */
object BidiText {
    /** First strong isolate: the direction of the unit comes from its first strong letter. */
    const val FSI = '⁨'

    /** Pop directional isolate: ends the unit that [FSI] opened. */
    const val PDI = '⁩'

    /** No-break space: a name that holds this instead of a plain space never wraps inside itself. */
    const val NBSP = ' '

    /** [text] as one unit for the bidi algorithm. */
    fun isolate(text: String): String = "$FSI$text$PDI"

    /** The build as one unit: `v<version> (<sha>)`, parentheses the right way round in any language. */
    fun buildLabel(version: String, sha: String): String = isolate("v$version ($sha)")

    /** The line at the foot of Home: the author, then the build. [madeBy] is already isolated by its own string. */
    fun byline(madeBy: String, version: String, sha: String): String = "$madeBy · ${buildLabel(version, sha)}"
}
