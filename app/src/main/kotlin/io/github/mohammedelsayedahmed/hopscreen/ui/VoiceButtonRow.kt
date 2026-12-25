package io.github.mohammedelsayedahmed.hopscreen.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import io.github.mohammedelsayedahmed.hopscreen.voice.VoiceButton
import io.github.mohammedelsayedahmed.hopscreen.voice.VoiceSetup
import io.github.mohammedelsayedahmed.hopscreen.voice.VoiceWinner

/**
 * The switch of the car's voice button (#141, AgDR-0023), and the one dialog that it may need. It looks
 * again at each return to the screen, because the user makes the choice in Android's own chooser, and
 * because Android drops that choice when another app is added. The switch stays on only when Hopscreen
 * really gets the button: closing the dialog without the choice turns it off.
 */
@Composable
internal fun VoiceButtonRow() {
    val context = LocalContext.current
    var look by remember { mutableStateOf<Pair<VoiceSetup, VoiceWinner>>(stored(context) to VoiceWinner.None) }
    var stillAsks by remember { mutableStateOf(false) }

    fun lookAgain() {
        look = VoiceButton.look(context)
        if (look.first == VoiceSetup.STILL_ASKS) stillAsks = true
    }

    fun turn(on: Boolean) {
        VoiceButton.turn(context, on)
        stillAsks = false
        lookAgain()
    }

    LifecycleResumeEffect(Unit) {
        lookAgain()
        onPauseOrDispose { }
    }
    LifecycleStartEffect(Unit) {
        onStopOrDispose { VoiceButton.leftSetup(context) }
    }

    val (setup, winner) = look
    SwitchRow(
        stringResource(R.string.adv_voice), stringResource(R.string.adv_voice_body),
        setup != VoiceSetup.OFF && setup != VoiceSetup.STILL_ASKS, "advanced.voice_button", start = 16.dp, // as the choices above it
    ) { turn(it) }

    if (stillAsks) {
        VoiceDialog("voice_still_asks", stringResource(R.string.adv_voice_still_asks), stringResource(R.string.adv_voice_still_asks_body),
            stringResource(R.string.adv_voice_ok), onAction = { stillAsks = false }, onCancel = null) { stillAsks = false }
    } else if (setup == VoiceSetup.CHOOSE) {
        VoiceDialog("voice_choose", stringResource(R.string.adv_voice_choose), stringResource(R.string.adv_voice_choose_body),
            stringResource(R.string.adv_voice_choose_go), onAction = { open(context, VoiceButton.setupIntent()) }, onCancel = { turn(false) })
    } else if (winner is VoiceWinner.Other && setup == VoiceSetup.OTHER_APP) {
        val app = VoiceButton.appName(context, winner.packageName)
        VoiceDialog("voice_other_app", stringResource(R.string.adv_voice_other, app), stringResource(R.string.adv_voice_other_body),
            stringResource(R.string.adv_voice_other_go),
            onAction = { open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", winner.packageName, null))) },
            onCancel = { turn(false) })
    }
}

/** What the switch shows before the first look, so that it does not move when the screen opens. */
private fun stored(context: Context) = if (AppSettings.wheelVoiceButton(context)) VoiceSetup.READY else VoiceSetup.OFF

/** [onCancel] is null for a dialog with one button; then a tap outside closes it with [onDismiss]. */
@Composable
private fun VoiceDialog(
    log: String,
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
    onCancel: (() -> Unit)?,
    onDismiss: () -> Unit = { onCancel?.invoke() },
) {
    LaunchedEffect(log) { ActivityLog.dialog(log) }
    AlertDialog(
        onDismissRequest = {
            ActivityLog.dialog(log, "dismiss")
            onDismiss()
        },
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Text,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = tracked("advanced.$log.go", action = onAction)) { Text(action, color = Dash.Text) }
        },
        dismissButton = onCancel?.let {
            {
                TextButton(onClick = tracked("advanced.$log.cancel", action = it)) {
                    Text(stringResource(R.string.profiles_cancel), color = Dash.Secondary)
                }
            }
        },
    )
}

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }.onFailure { VoiceButton.logger(context).log("voice button: a system screen did not open: ${it.javaClass.simpleName}") }
}
