package io.github.mohammedelsayedahmed.hopscreen.carui

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.ComposeView
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.video.CarPart
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/**
 * Home as a part on the layer of the new car screen (#250). Set [units] before the part is made. [onDrawn] runs on
 * each drawing of the look that Home has while Android Auto runs, with the view that draws it.
 */
internal class CarHome(
    context: Context,
    private val onOpenAa: () -> Unit,
    private val onAllApps: () -> Unit,
    private val onDrawn: (View) -> Unit,
) {
    private val keys = MusicKeys.of(context)

    var units by mutableStateOf(CarUnits(0, 0))

    /** The state that the start guide explains, or null while Android Auto runs. */
    var guide by mutableStateOf<CarScreen?>(CarScreen.STARTING)

    val part = CarPart { viewContext ->
        ComposeView(viewContext).also { view ->
            view.setContent {
                val running = guide == null
                Home(units, guide, keys, onOpenAa, onAllApps, if (running) Modifier.drawBehind { onDrawn(view) } else Modifier)
            }
        }
    }

    init {
        NightMode.forget()
        // Before the first drawing, or a day page would first show in the night look.
        NightMode.current(context)
    }
}

/** Home in the look for day or night: the same value that Android Auto gets. */
@Composable
internal fun Home(
    units: CarUnits, guide: CarScreen?, keys: MusicKeys, onOpenAa: () -> Unit, onAllApps: () -> Unit, modifier: Modifier = Modifier,
) {
    val night by NightMode.night.collectAsState()
    // Nobody knows without a location. Night then: today's page is always dark, and a white page would dazzle at night.
    CarUi(units, night = night ?: true) { HomePage(guide, keys, onOpenAa, onAllApps, modifier) }
}
