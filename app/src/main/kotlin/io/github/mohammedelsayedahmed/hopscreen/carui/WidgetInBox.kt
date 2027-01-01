package io.github.mohammedelsayedahmed.hopscreen.carui

import android.content.res.Configuration
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

/**
 * The phone's widget in its box on the clock card (#262, docs/car-screen.md). The widget's own app draws into a view of
 * this window, so the widget gets the density, the language and the day or night of the car's screen.
 *
 * The box is see-through until the widget shows something of its own, and [onShows] hears each change of [shows]. So
 * the driver never sees a waiting text or an error text, and the prayer moves only for a widget that is there.
 * [unitsPerDp] is one dp of this display in units.
 */
@Composable
internal fun WidgetInBox(
    widget: HomeWidget.Hosted, box: WidgetBox, unitsPerDp: Float, shows: Boolean, onShows: (Boolean) -> Unit, modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = CarUi.colors
    val tell by rememberUpdatedState(onShows)
    // Home listens while its window lives, also while Android Auto covers it: the widget is then up to date when Home opens.
    // One listener for the life of the box, not for one widget: Compose makes the view of a new widget before it ends the old
    // effect, and the end of the last listener makes the host forget every view. The new widget would then stand still.
    DisposableEffect(Unit) {
        HomeWidget.listen(context)
        onDispose { HomeWidget.stopListening() }
    }
    LaunchedEffect(widget.id, shows) {
        if (!shows) delay(HomeWidget.SILENT_AFTER_MS)
        HomeWidget.showed(context, widget.id, shows)
    }
    Box(modifier.size(box.width.dp, box.height.dp).alpha(if (shows) 1f else 0f), contentAlignment = Alignment.Center) {
        // The round corners and the dark layer belong to the widget: it can be smaller than its box.
        Box(Modifier.size(box.widgetWidth.dp, box.widgetHeight.dp).clip(RoundedCornerShape(WIDGET_CORNER.dp))) {
            // A new view for a new size and for the other look: the widget's app draws for the size and the look that it hears.
            key(widget.id, box, colors.night) {
                AndroidView(
                    factory = { window ->
                        val look = window.createConfigurationContext(Configuration().apply {
                            uiMode = if (colors.night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                        })
                        val view = HomeWidget.view(look, widget) ?: return@AndroidView View(window)
                        val (widthDp, heightDp) = box.widgetDp(unitsPerDp)
                        HomeWidget.tellSize(look, widget.id, widthDp, heightDp)
                        view.onShows = { tell(it) }
                        tell(view.shows)
                        view
                    },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { (it as? WidgetView)?.onShows = null },
                )
            }
            Box(Modifier.fillMaxSize().background(colors.widgetLayer))
        }
    }
}

private const val WIDGET_CORNER = 28
