package io.github.mohammedelsayedahmed.hopscreen.carui

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.video.CarPart
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home as a part on the layer of the new car screen (#250), with Settings (#263) in its place. Set [units] before the part is made. [onDrawn] runs on
 * each drawing of the look that Home has while Android Auto runs, with the view that draws it.
 */
internal class CarHome(
    context: Context,
    private val calls: CarCalls,
    private val onOpenAa: () -> Unit,
    private val onAllApps: () -> Unit,
    private val onSettings: () -> Unit,
    private val onDrawn: (View) -> Unit,
) {
    private val keys = MusicKeys.of(context)

    var units by mutableStateOf(CarUnits(0, 0))

    /** The state that the start guide explains, or null while Android Auto runs. */
    var guide by mutableStateOf<CarScreen?>(CarScreen.STARTING)

    /** Settings shows in the place of the cards of Home. */
    var settings by mutableStateOf(false)

    /** Home has the Settings card. */
    var settingsCard by mutableStateOf(true)

    val part = CarPart { viewContext ->
        ComposeView(viewContext).also { view ->
            view.setContent {
                val running = guide == null
                CarPage(units) {
                    if (settings) {
                        SettingsPage()
                    } else {
                        HomePage(
                            guide, keys, calls, onOpenAa, onAllApps, onSettings.takeIf { settingsCard },
                            if (running) Modifier.drawBehind { onDrawn(view) } else Modifier,
                        )
                    }
                }
            }
        }
    }

    init {
        NightMode.forget()
        // Before the first drawing, or a day page would first show in the night look.
        NightMode.current(context)
    }
}

/** A page of ours in the look for day or night: the same value that Android Auto gets. */
@Composable
internal fun CarPage(units: CarUnits, content: @Composable () -> Unit) {
    val night by NightMode.night.collectAsState()
    CarUi(units, night, content)
}

/** Asks if it is night, again with each new [minute]. Android Auto's session asks for it too, but only while it runs. */
@Composable
internal fun FollowDayAndNight(minute: String) {
    val context = LocalContext.current
    LaunchedEffect(minute) { withContext(Dispatchers.Default) { NightMode.current(context) } }
}
