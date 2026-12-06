package io.github.mohammedelsayedahmed.hopscreen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import io.github.mohammedelsayedahmed.hopscreen.update.UpdateChannel
import io.github.mohammedelsayedahmed.hopscreen.update.UpdateChecker
import io.github.mohammedelsayedahmed.hopscreen.settings.updateAutoCheck
import io.github.mohammedelsayedahmed.hopscreen.settings.updateChannel
import io.github.mohammedelsayedahmed.hopscreen.settings.setUpdateChannel

// The Updates screen of the GitHub flavor. The Play flavor has no update code (AgDR-0011).

@Composable
fun UpdatesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var choosing by remember { mutableStateOf(false) }
    SubScreen(stringResource(R.string.adv_updates), "advanced.updates", onBack) {
        settingsTick().intValue
        val channel = AppSettings.updateChannel(context)
        if (choosing) {
            UpdateChannelDialog(channel, onClose = { choosing = false }) { AppSettings.setUpdateChannel(context, it) }
        }
        DashGroup {
            SwitchRow(
                stringResource(R.string.adv_check_auto), stringResource(R.string.adv_check_auto_body),
                AppSettings.updateAutoCheck(context), "advanced.update_auto",
            ) {
                AppSettings.putBoolean(context, "update_auto_check", it)
                UpdateChecker.onAutoCheckChanged(context)
            }
            RowDivider(start = 20.dp)
            ChevronRow(stringResource(R.string.adv_update_channel), stringResource(channel.nameRes()), "advanced.update_channel") {
                choosing = true
            }
            RowDivider(start = 20.dp)
            ChevronRow(stringResource(R.string.adv_check_now), stringResource(R.string.adv_check_now_body), "advanced.update_now") {
                UpdateChecker.checkNow(context, manual = true)
            }
        }
    }
}

private fun UpdateChannel.nameRes(): Int = when (this) {
    UpdateChannel.STABLE -> R.string.update_channel_stable
    UpdateChannel.PREVIEW -> R.string.update_channel_preview
}

private fun UpdateChannel.bodyRes(): Int = when (this) {
    UpdateChannel.STABLE -> R.string.update_channel_stable_body
    UpdateChannel.PREVIEW -> R.string.update_channel_preview_body
}

/** The update channel choice: one radio row per channel, then the note about going back. A tap saves and closes. */
@Composable
private fun UpdateChannelDialog(current: UpdateChannel, onClose: () -> Unit, onPick: (UpdateChannel) -> Unit) {
    LaunchedEffect(Unit) { ActivityLog.dialog("update_channel") }
    AlertDialog(
        onDismissRequest = {
            ActivityLog.dialog("update_channel", "cancel")
            onClose()
        },
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Text,
        title = { Text(stringResource(R.string.adv_update_channel)) },
        text = {
            Column {
                Column(Modifier.selectableGroup()) {
                    UpdateChannel.entries.forEach { channel ->
                        val on = channel == current
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .selectable(selected = on, role = Role.RadioButton, onClick = tracked("advanced.update_channel.${channel.stored}") {
                                    ActivityLog.dialog("update_channel", channel.stored)
                                    if (!on) onPick(channel)
                                    onClose()
                                })
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(
                                selected = on,
                                onClick = null, // tap logged by the row
                                colors = RadioButtonDefaults.colors(selectedColor = Dash.Text, unselectedColor = Dash.Secondary),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(channel.nameRes()), color = Dash.Text, fontSize = 16.sp)
                                Text(stringResource(channel.bodyRes()), color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp)
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.update_channel_note),
                    color = Dash.Muted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(start = 4.dp, top = 12.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = tracked("advanced.update_channel_cancel") {
                    ActivityLog.dialog("update_channel", "cancel")
                    onClose()
                },
            ) { Text(stringResource(R.string.update_channel_cancel), color = Dash.Text) }
        },
    )
}
