package io.github.mohammedelsayedahmed.hopscreen.usage

import java.util.Locale

/**
 * The patterns of docs/agdr/AgDR-0019-usage-counts-aptabase.md. A text from the car or the phone leaves only after
 * one of these functions: a value that does not fit becomes `none` or `other`, so a serial number, a long number or
 * a name in another script never leaves the phone.
 */
internal object UsagePatterns {

    /** The value for an empty text, or for a code that fails its pattern. */
    const val NONE = "none"

    /** The value for a text that fails its pattern. */
    const val OTHER = "other"

    /** A text after [text]: upper case Latin letters, digits, space, plus, dot and hyphen, at most 24 characters. */
    val TEXT = Regex("[A-Z0-9][A-Z0-9 +.-]{0,23}")

    /** A run of 5 or more digits, such as a serial number or a phone number. [TEXT] and [VERSION] must not hold one. */
    val LONG_NUMBER = Regex("[0-9]{5}")

    /** A QDLink code: `CarFactory`, `CarType` or `HUFactory`. */
    val CODE = Regex("[0-9A-Z]{1,8}")

    /** The project base of the QDLink table, such as `SS11`. */
    val PROJECT = Regex("[0-9A-Z]{1,12}")

    /** The car software version from QDLink `CAR_INFO`. */
    val VERSION = Regex("[0-9A-Z][0-9A-Z.-]{0,15}")

    /** The top frame of a crash in Hopscreen's own code, as `Class.method`, without the package prefix. */
    val FRAME = Regex("[A-Za-z0-9_.$]{1,120}")

    /** A calendar month, such as `2026-12`. */
    val MONTH = Regex("[0-9]{4}-(0[1-9]|1[0-2])")

    /** An ISO week, such as `2026-W53`. */
    val WEEK = Regex("[0-9]{4}-W(0[1-9]|[1-4][0-9]|5[0-3])")

    /** A day, such as `2026-12-13`. usage.json keeps the install day in this form. */
    val DAY = Regex("[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])")

    /** `Build.VERSION.RELEASE`, such as `14` or `8.1.0`: at most 10 characters of digits and dots. */
    val OS_VERSION = Regex("[0-9][0-9.]{0,9}")

    /** The language of the phone, with its region when it has one: `ar`, `ar-EG`. */
    val LOCALE = Regex("[a-z]{2,3}(-[A-Z]{2})?")

    /** The app version: a release `1.1.0`, or a preview `1.1.0-preview.4` (AgDR-0009). */
    val APP_VERSION = Regex("[0-9]{1,2}\\.[0-9]{1,2}\\.[0-9]{1,2}(-preview\\.[0-9]{1,2})?")

    /** `Build.VERSION.SDK_INT`, such as `34`. */
    val SDK_LEVEL = Regex("[0-9]{2,3}")

    private val SPACES = Regex("\\s+")
    private val LEADING_VERSION = Regex("^[0-9][0-9.]*")
    private val LANGUAGE = Regex("[a-z]{2,3}")
    private val REGION = Regex("[A-Z]{2}")

    /**
     * A free text from the car or the phone, such as the CarbitLink `carBrand`, made safe to send. The text is
     * trimmed, made upper case and its runs of spaces become one space. Then it must match [TEXT] and hold no
     * [LONG_NUMBER]. An empty text becomes [NONE]; any other text that fails becomes [OTHER].
     */
    fun text(raw: String?): String {
        val text = raw.orEmpty().trim().uppercase(Locale.ROOT).replace(SPACES, " ")
        return when {
            text.isEmpty() -> NONE
            isText(text) -> text
            else -> OTHER
        }
    }

    /** True when [value] is a text that [text] lets through as it is. */
    fun isText(value: String): Boolean = TEXT.matches(value) && !LONG_NUMBER.containsMatchIn(value)

    /** A QDLink code, trimmed, or [NONE] when it fails [CODE]. The case does not change. */
    fun code(raw: String?): String = raw?.trim()?.takeIf { CODE.matches(it) } ?: NONE

    /** A project base, trimmed, or [NONE] when it fails [PROJECT]. */
    fun project(raw: String?): String = raw?.trim()?.takeIf { PROJECT.matches(it) } ?: NONE

    /**
     * A car software version, trimmed. An empty one becomes [NONE]. One that fails [VERSION], or holds a
     * [LONG_NUMBER], becomes [OTHER]: AgDR-0019 turns a long number from the car into `other`, and [VERSION] alone
     * would let an ID of 16 digits through.
     */
    fun version(raw: String?): String {
        val text = raw.orEmpty().trim()
        return when {
            text.isEmpty() -> NONE
            VERSION.matches(text) && !LONG_NUMBER.containsMatchIn(text) -> text
            else -> OTHER
        }
    }

    /**
     * `Build.VERSION.RELEASE` as [OS_VERSION] takes it: the leading digits and dots, at most 10 characters.
     * A release that starts with no digit becomes `0`.
     */
    fun osVersion(release: String?): String =
        LEADING_VERSION.find(release.orEmpty().trim())?.value?.take(10) ?: "0"

    /** The language of [locale], with its region when the region is 2 letters, as [LOCALE] takes it. */
    fun locale(locale: Locale): String {
        val language = locale.language.lowercase(Locale.ROOT).takeIf { LANGUAGE.matches(it) } ?: "und"
        val region = locale.country.takeIf { REGION.matches(it) }
        return if (region == null) language else "$language-$region"
    }
}
