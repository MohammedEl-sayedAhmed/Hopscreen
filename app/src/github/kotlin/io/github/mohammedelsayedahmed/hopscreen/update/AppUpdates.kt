package io.github.mohammedelsayedahmed.hopscreen.update

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.ui.RowDivider
import io.github.mohammedelsayedahmed.hopscreen.ui.SettingsRow as ListRow
import io.github.mohammedelsayedahmed.hopscreen.ui.UpdatesScreen as UpdatesPage

/**
 * What the shared code uses from the update feature. The GitHub flavor has this real implementation.
 * The Play flavor has an object with the same name and the same members that does nothing
 * (src/play/.../update/AppUpdates.kt), so no update class exists in a Play build (AgDR-0011).
 */
object AppUpdates {

    /** Called when the app opens. Silent unless a newer version exists. */
    fun checkIfDue(context: Context) = UpdateChecker.checkIfDue(context)

    /** The "Check for updates" row of Settings, with the divider under it. */
    @Composable
    fun SettingsRow() {
        val context = LocalContext.current
        ListRow(
            "settings.check_updates",
            rememberVectorPainter(Icons.Rounded.Refresh),
            stringResource(R.string.settings_updates),
            stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
        ) { UpdateChecker.checkNow(context, manual = true) }
        RowDivider()
    }

    /** The "Updates" row of Advanced, with the divider above it. */
    @Composable
    fun AdvancedRow(onOpen: () -> Unit) {
        RowDivider()
        ListRow("advanced.updates", rememberVectorPainter(Icons.Rounded.Refresh), stringResource(R.string.adv_updates), stringResource(R.string.adv_updates_body), onOpen)
    }

    /** The Updates screen. */
    @Composable
    fun UpdatesScreen(onBack: () -> Unit) = UpdatesPage(onBack)
}
