package io.github.mohammedelsayedahmed.hopscreen.carui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * The units of our own car pages (docs/car-screen.md). All sizes there are for a screen of 1760 x 720.
 * [scale] is the px of one unit, and [width] is the width of the screen in units. The height is always 720.
 * Units of the same screen are equal, so a page change does not compose the whole page again.
 */
@Immutable
internal data class CarUnits(private val widthPx: Int, private val heightPx: Int) {
    val scale = heightPx / HEIGHT
    val width = if (heightPx > 0) widthPx * HEIGHT / heightPx else 0f

    /** The wide layout. Else the sheet's "Narrow" columns count. */
    val wide = width >= WIDE

    /** False for a screen that has no design: too narrow, or portrait. */
    val designed = width >= NARROWEST

    /** The value for this layout. */
    fun <T> pick(wide: T, narrow: T): T = if (this.wide) wide else narrow

    companion object {
        const val HEIGHT = 720f
        private const val WIDE = 1700f
        private const val NARROWEST = 1200f
    }
}

/** The colours of our own car pages. The names are the tokens of docs/car-screen.md. */
@Immutable
internal class CarColors(
    /** The page and the bar. */
    val ground: Color,
    val card: Color,
    val raised: Color,
    val text: Color,
    val text2: Color,
    /** A selected button, and the main button. [onInk] stands on it. */
    val ink: Color,
    val onInk: Color,
    /** A button that does not work yet. */
    val off: Color,
    /** Lines. */
    val track: Color,
    /** A call, and Answer. White stands on it. */
    val yes: Color,
    /** Hang up and Decline. White stands on it. */
    val no: Color,
    /** Lies over the phone's widget, so that a light one does not dazzle by night. */
    val widgetLayer: Color,
) {
    /** The night look. The phone's widget gets it as its night mode. */
    val night get() = this === Night

    companion object {
        val Day = CarColors(
            ground = Color(0xFFE9E9EC),
            card = Color(0xFFFFFFFF),
            raised = Color(0xFFEFEFF1),
            text = Color(0xFF111214),
            text2 = Color(0xFF4D4E53),
            ink = Color(0xFF111214),
            onInk = Color(0xFFFFFFFF),
            off = Color(0xFF7F8087),
            track = Color(0xFFD3D3D8),
            yes = Color(0xFF18794A),
            no = Color(0xFFC5302F),
            widgetLayer = Color.Transparent,
        )
        val Night = CarColors(
            ground = Color(0xFF111214),
            card = Color(0xFF1D1E22),
            raised = Color(0xFF2A2B30),
            text = Color(0xFFF4F4F5),
            text2 = Color(0xFFB4B5BB),
            ink = Color(0xFFF4F4F5),
            onInk = Color(0xFF111214),
            off = Color(0xFF6F7077),
            track = Color(0xFF3A3B41),
            yes = Color(0xFF1C7D4E),
            no = Color(0xFFC93A38),
            widgetLayer = Color(0x4D000000),
        )

        /** Nobody knows without a location. Night then: today's page is always dark, and a white page would dazzle at night. */
        fun of(night: Boolean?) = if (night == false) Day else Night
    }
}

private val LocalCarUnits = staticCompositionLocalOf { CarUnits(1760, 720) }
private val LocalCarColors = staticCompositionLocalOf { CarColors.Day }

/** What a part of our car pages reads: `CarUi.units` and `CarUi.colors`. */
internal object CarUi {
    val units: CarUnits
        @Composable @ReadOnlyComposable get() = LocalCarUnits.current
    val colors: CarColors
        @Composable @ReadOnlyComposable get() = LocalCarColors.current
}

/**
 * Everything inside uses the units of the car screen: 1.dp and 1.sp are both one unit. So the sizes of the build sheet
 * go into the code as they are, and the phone's density and font size change nothing.
 */
@Composable
internal fun CarUi(units: CarUnits, night: Boolean?, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalCarUnits provides units,
        LocalCarColors provides CarColors.of(night),
        LocalDensity provides Density(units.scale, fontScale = 1f),
        content = content,
    )
}

/** True when the page is in Arabic. Arabic letters need a higher line and no letter spacing. */
@Composable
@ReadOnlyComposable
private fun arabic() = LocalConfiguration.current.locales[0].language == "ar"

/** The text styles of the build sheet. Sizes are in units. */
internal object CarType {
    /** Titles and values. */
    @Composable
    @ReadOnlyComposable
    fun title(size: Float) = if (arabic()) style(size, FontWeight.Bold, 1.45f) else style(size, FontWeight.Bold, 1.12f, -0.015f)

    @Composable
    @ReadOnlyComposable
    fun text(size: Float) = style(size, FontWeight.Normal, if (arabic()) 1.45f else 1.25f)

    /** Button labels. Android's Arabic font has no medium weight, and the Latin words next to it would look bolder. */
    @Composable
    @ReadOnlyComposable
    fun label(size: Float) = if (arabic()) style(size, FontWeight.Normal, 1.45f) else style(size, FontWeight.Medium, 1.2f)

    /** The names in Android Auto's menu, which are English in every language. */
    fun menu(size: Float) = style(size, FontWeight.Medium, 1.2f)

    /** Large digits, such as the clock. Always Latin, so they are the same in Arabic. */
    fun digits(size: Float) = style(size, FontWeight.Medium, 1f, -0.035f)

    /** A phone number or a call time inside a text. Always Latin, so it is the same in Arabic. */
    fun latin(size: Float, weight: FontWeight) = style(size, weight, 1.2f)

    /** The time in the bar. */
    fun barTime(size: Float) = style(size, FontWeight.SemiBold, 1f)

    private fun style(size: Float, weight: FontWeight, line: Float, spacing: Float = 0f) = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = size.sp,
        fontWeight = weight,
        lineHeight = line.em,
        letterSpacing = spacing.em,
        // All digits get the same width, so a new minute or second moves nothing.
        fontFeatureSettings = "tnum",
        // The letters stand in the middle of their line, and the line has its full height also at the top and the bottom.
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}

/**
 * One text of a car page. When it is wider than its place, as with some phone makers' fonts, it gets smaller, down to
 * [smallest] of its size. After that, the end is cut with "…".
 */
@Composable
internal fun CarText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
    smallest: Float = 0.7f,
) {
    BasicText(
        text = text,
        modifier = modifier,
        // Two lines of a title get about the same length.
        style = style.merge(color = color, textAlign = align, lineBreak = if (maxLines > 1) LineBreak.Heading else LineBreak.Simple),
        maxLines = maxLines,
        softWrap = maxLines > 1,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(style.fontSize * smallest, style.fontSize, 1.sp),
    )
}

/**
 * Gives large digits a line as high as their size, as on the build sheet. Compose never makes the first or the last
 * line of a text lower than its font, which is about a sixth more.
 */
internal fun Modifier.digitsLine(size: Float) = height(size.dp).wrapContentHeight(unbounded = true)

/** The colour of a surface under a finger: a little of [content] in [surface]. No motion. */
@Composable
internal fun pressedColor(surface: Color, content: Color, touches: MutableInteractionSource): Color {
    val pressed by touches.collectIsPressedAsState()
    return if (pressed) lerp(surface, content, 0.16f) else surface
}
