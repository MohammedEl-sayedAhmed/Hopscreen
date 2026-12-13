package io.github.mohammedelsayedahmed.hopscreen.update

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/**
 * The Play flavor has no update code: Google Play updates the app. This object has the members that
 * the shared code calls, and every one of them does nothing. The GitHub flavor has the real object
 * with the same name (src/github/.../update/AppUpdates.kt). See AgDR-0011.
 */
object AppUpdates {

    fun checkIfDue(@Suppress("UNUSED_PARAMETER") context: Context) = Unit

    /** `update_check` and `update_channel` of the usage counts: a Play build has no update check. */
    fun usageValues(@Suppress("UNUSED_PARAMETER") context: Context): Pair<String, String> = "none" to "none"

    @Composable
    fun SettingsRow() = Unit

    @Composable
    fun AdvancedRow(@Suppress("UNUSED_PARAMETER") onOpen: () -> Unit) = Unit

    /** No row opens this screen in the Play flavor. If it opens anyway, it goes straight back. */
    @Composable
    fun UpdatesScreen(onBack: () -> Unit) {
        LaunchedEffect(Unit) { onBack() }
    }
}
