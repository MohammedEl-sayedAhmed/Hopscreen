package io.github.mohammedelsayedahmed.hopscreen.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

/** The colour of the logo tile in every mode: the white needle always sits on this near-black. */
val LogoTile = Color(0xFF111214)

/**
 * Hopscreen's mono palette, taken from the logo: white on near-black #111214.
 * No hue at all. A state that needs the driver is shown by a solid [text] fill, not by a colour.
 */
@Immutable
class HopColors(
    val background: Color,
    val tile: Color,
    val raised: Color,
    val line: Color,
    val text: Color,
    val secondary: Color,
    val muted: Color,
    val dim: Color,
    val track: Color,
)

/** The dark palette. The car screen always uses it, whatever mode the phone is in. */
internal val DarkHop = HopColors(
    background = Color(0xFF111214),
    tile = Color(0xFF18191C),
    raised = Color(0xFF212226),
    line = Color(0x14FFFFFF),
    text = Color(0xFFF4F4F5),
    secondary = Color(0xFFA4A5AA),
    muted = Color(0xFF86878D),
    dim = Color(0xFF45464B),
    track = Color(0xFF26272B),
)

private val LightHop = HopColors(
    background = Color(0xFFF6F6F7),
    tile = Color(0xFFFFFFFF),
    raised = Color(0xFFECECEE),
    line = Color(0x1A111214),
    text = Color(0xFF111214),
    secondary = Color(0xFF4D4E53),
    muted = Color(0xFF6B6C72),
    dim = Color(0xFFC2C3C7),
    track = Color(0xFFE2E2E5),
)

private val LocalHop = staticCompositionLocalOf { DarkHop }

/** The palette of the current mode, for the screens that draw their own parts. */
object Dash {
    val Background: Color @Composable @ReadOnlyComposable get() = LocalHop.current.background
    val Tile: Color @Composable @ReadOnlyComposable get() = LocalHop.current.tile
    val Raised: Color @Composable @ReadOnlyComposable get() = LocalHop.current.raised
    val TileBorder: Color @Composable @ReadOnlyComposable get() = LocalHop.current.line
    val Text: Color @Composable @ReadOnlyComposable get() = LocalHop.current.text
    val Secondary: Color @Composable @ReadOnlyComposable get() = LocalHop.current.secondary
    val Muted: Color @Composable @ReadOnlyComposable get() = LocalHop.current.muted
    val Dim: Color @Composable @ReadOnlyComposable get() = LocalHop.current.dim
    val Track: Color @Composable @ReadOnlyComposable get() = LocalHop.current.track
}

private fun scheme(c: HopColors, dark: Boolean): ColorScheme {
    val outline = if (dark) Color(0xFF46474C) else Color(0xFFC2C3C7)
    return if (dark) {
        darkColorScheme(
            primary = c.text, onPrimary = c.background,
            primaryContainer = c.raised, onPrimaryContainer = c.text,
            secondary = c.secondary, onSecondary = c.background,
            tertiary = c.text, onTertiary = c.background,
            tertiaryContainer = c.raised, onTertiaryContainer = c.text,
            error = c.text, onError = c.background,
            background = c.background, onBackground = c.text,
            surface = c.background, onSurface = c.text,
            surfaceVariant = c.raised, onSurfaceVariant = c.secondary,
            surfaceContainerLowest = Color(0xFF0C0D0E), surfaceContainerLow = Color(0xFF141517),
            surfaceContainer = c.tile, surfaceContainerHigh = c.raised, surfaceContainerHighest = Color(0xFF2A2B2F),
            outline = outline, outlineVariant = c.track,
        )
    } else {
        lightColorScheme(
            primary = c.text, onPrimary = c.background,
            primaryContainer = c.raised, onPrimaryContainer = c.text,
            secondary = c.secondary, onSecondary = c.background,
            tertiary = c.text, onTertiary = c.background,
            tertiaryContainer = c.raised, onTertiaryContainer = c.text,
            error = c.text, onError = c.background,
            background = c.background, onBackground = c.text,
            surface = c.background, onSurface = c.text,
            surfaceVariant = c.raised, onSurfaceVariant = c.secondary,
            surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFF1F1F2),
            surfaceContainer = c.tile, surfaceContainerHigh = c.raised, surfaceContainerHighest = Color(0xFFE4E4E7),
            outline = outline, outlineVariant = c.track,
        )
    }
}

// Hierarchy comes from size and colour; weights stay at 400 and 500.
private val Base = Typography()
private val Type = Base.copy(
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Medium),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Medium),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Medium),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.Medium),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Medium),
)

/** Follows the phone's dark or light setting. */
@Composable
fun HopscreenTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkHop else LightHop
    CompositionLocalProvider(LocalHop provides colors) {
        MaterialTheme(colorScheme = scheme(colors, dark), typography = Type, content = content)
    }
}
