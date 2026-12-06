package io.github.mohammedelsayedahmed.hopscreen.ui

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaAudioRoute
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.AaSize
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.CarOrientation
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.FitChoice
import io.github.mohammedelsayedahmed.hopscreen.settings.CarProfiles
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import io.github.mohammedelsayedahmed.hopscreen.update.UpdateChannel
import io.github.mohammedelsayedahmed.hopscreen.update.UpdateChecker

/** The page behind Settings' one Advanced row: Car picture, Sound and mic, Updates, and Developer tools once opened. */
@Composable
fun AdvancedScreen(onBack: () -> Unit, onCarPicture: () -> Unit, onSound: () -> Unit, onUpdates: () -> Unit, onDeveloper: () -> Unit) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.settings_advanced), "advanced", onBack) {
        GroupLabel(stringResource(R.string.settings_group_experts))
        DashGroup {
            SettingsRow("advanced.car_picture", painterResource(R.drawable.ic_car), stringResource(R.string.adv_car_picture), stringResource(R.string.adv_car_picture_body), onCarPicture)
            RowDivider()
            SettingsRow("advanced.sound", painterResource(R.drawable.ic_mic), stringResource(R.string.adv_sound), stringResource(R.string.adv_sound_body), onSound)
            RowDivider()
            SettingsRow("advanced.updates", rememberVectorPainter(Icons.Rounded.Refresh), stringResource(R.string.adv_updates), stringResource(R.string.adv_updates_body), onUpdates)
            // Hidden until About's version has been tapped 7 times.
            if (AppSettings.developerToolsUnlocked(context)) {
                RowDivider()
                SettingsRow("advanced.developer", painterResource(R.drawable.ic_code), stringResource(R.string.adv_dev), stringResource(R.string.adv_dev_body), onDeveloper)
            }
        }
    }
}

@Composable
fun CarPictureScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(false) }
    SubScreen(stringResource(R.string.adv_car_picture), "advanced.car_picture", onBack) {
        ReconnectOnVideoChange()
        settingsTick().intValue // redraw when a setting changes, for example when a profile loads
        val auto = stringResource(R.string.adv_auto)

        SettingBlock(stringResource(R.string.adv_picture_size), stringResource(R.string.adv_picture_size_body)) {
            val sizes = AaSize.values()
            val labels = listOf(auto, stringResource(R.string.adv_720p), stringResource(R.string.adv_1080p))
            SegmentedBar(sizes.mapIndexed { i, s -> Opt(s.stored, labels[i]) }, AppSettings.aaSize(context).ordinal, "advanced.picture_size") {
                AppSettings.putString(context, "aa_picture_size", sizes[it].stored)
            }
        }

        SettingBlock(stringResource(R.string.adv_fit), stringResource(R.string.adv_fit_body)) {
            val fits = FitChoice.values()
            val items = listOf(
                ChoiceItem("best", stringResource(R.string.adv_fit_best), stringResource(R.string.adv_fit_best_body)) { FitPicture(FitChoice.BEST) },
                ChoiceItem("whole", stringResource(R.string.adv_fit_whole), stringResource(R.string.adv_fit_whole_body)) { FitPicture(FitChoice.WHOLE) },
                ChoiceItem("fill", stringResource(R.string.adv_fit_fill), stringResource(R.string.adv_fit_fill_body)) { FitPicture(FitChoice.FILL) },
            )
            ChoiceCard(items, AppSettings.fitChoice(context).ordinal, "advanced.fit") { AppSettings.setFitChoice(context, fits[it]) }
        }

        SettingBlock(stringResource(R.string.adv_text_size), stringResource(R.string.adv_text_size_body)) {
            val textAuto = AppSettings.videoDpiAuto(context)
            SegmentedBar(
                listOf(Opt("auto", auto), Opt("number", stringResource(R.string.adv_text_number))),
                if (textAuto) 0 else 1,
                "advanced.text_size",
            ) { AppSettings.putBoolean(context, "video_dpi_auto", it == 0) }
            if (textAuto) {
                val picture = AaServiceDiscovery.configFromSettings(context).resolution
                Text(
                    stringResource(R.string.adv_text_auto_now, AppSettings.autoVideoDpi(picture.width, picture.height)),
                    color = Dash.Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
            } else {
                NumberField(
                    value = AppSettings.manualVideoDpi(context).toString(),
                    label = stringResource(R.string.adv_dpi_label),
                    range = DPI_RANGE,
                    log = "advanced.text_size_dpi",
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { AppSettings.putString(context, "video_dpi_manual", it) }
            }
        }

        SettingBlock(stringResource(R.string.adv_shape), stringResource(R.string.adv_shape_body)) {
            val shapes = CarOrientation.values()
            val labels = listOf(auto, stringResource(R.string.adv_shape_wide), stringResource(R.string.adv_shape_tall))
            SegmentedBar(shapes.mapIndexed { i, s -> Opt(s.stored, labels[i]) }, AppSettings.carOrientation(context).ordinal, "advanced.shape") {
                AppSettings.putString(context, "car_orientation", shapes[it].stored)
            }
        }

        GroupLabel(stringResource(R.string.adv_group_cars))
        DashGroup {
            ChevronRow(stringResource(R.string.adv_profiles), stringResource(R.string.adv_profiles_body), "advanced.car_profiles") { profiles = true }
        }
    }
    if (profiles) CarProfilesFlow { profiles = false }
}

@Composable
fun SoundMicScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.adv_sound), "advanced.sound", onBack) {
        settingsTick().intValue
        SettingBlock(stringResource(R.string.adv_route), stringResource(R.string.adv_route_body)) {
            // The phone's own Bluetooth comes first: it is the default.
            val routes = listOf(AaAudioRoute.PHONE_DIRECT, AaAudioRoute.BT_PREFERRED, AaAudioRoute.DEVICE_ONLY)
            val items = listOf(
                ChoiceItem("phone", stringResource(R.string.adv_route_phone), stringResource(R.string.adv_route_phone_body)),
                ChoiceItem("bluetooth", stringResource(R.string.adv_route_bt), stringResource(R.string.adv_route_bt_body)),
                ChoiceItem("device", stringResource(R.string.adv_route_device), stringResource(R.string.adv_route_device_body)),
            )
            ChoiceCard(items, routes.indexOf(AppSettings.aaAudioRoute(context)), "advanced.route") {
                AppSettings.putString(context, "aa_audio_route", routes[it].stored)
            }
        }
    }
}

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
            ) { AppSettings.putBoolean(context, "update_auto_check", it) }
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

/** The stored text size, in DPI, that a typed number may take. */
private val DPI_RANGE = 80..640

private val FitFrameWidth = 84.dp
private val FitFrameHeight = 32.dp

/**
 * A small drawing of what a "Fit to screen" choice does to the picture on the car screen (the dark
 * frame). Screen readers skip it: the choice's title and text next to it say the same.
 */
@Composable
private fun FitPicture(choice: FitChoice) {
    val screen = Color(0xFF0B0B0C)
    val picture = Color(0xFF3A3B40)
    val ink = Color(0xFFB8B9BE)
    val edge = Dash.TileBorder
    Canvas(Modifier.size(FitFrameWidth, FitFrameHeight).clearAndSetSemantics {}) {
        val round = CornerRadius(4.dp.toPx())
        val shape = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), round)) }
        clipPath(shape) {
            drawRect(screen, size = size)
            when (choice) {
                // Android Auto draws to the car screen's own shape: no bars, nothing cut.
                FitChoice.BEST -> drawFrame(Offset.Zero, size, picture, ink)
                // All of the 16:9 picture, black bars at the sides.
                FitChoice.WHOLE -> {
                    val w = size.height * 16f / 9f
                    drawFrame(Offset((size.width - w) / 2f, 0f), Size(w, size.height), picture, ink)
                }
                // The 16:9 picture is scaled to the screen's width, so its top and bottom are cut off.
                FitChoice.FILL -> {
                    val h = size.width * 9f / 16f
                    drawFrame(Offset(0f, (size.height - h) / 2f), Size(size.width, h), picture, ink)
                }
            }
        }
        drawRoundRect(edge, size = size, cornerRadius = round, style = Stroke(1.dp.toPx()))
    }
}

/** The picture: a grey card with three short lines for Android Auto's own screen. */
private fun DrawScope.drawFrame(at: Offset, frame: Size, picture: Color, ink: Color) {
    drawRect(picture, topLeft = at, size = frame)
    val line = 2.dp.toPx()
    val x = at.x + frame.width * 0.12f
    for ((i, share) in listOf(0.38f, 0.28f, 0.2f).withIndex()) {
        drawRoundRect(
            ink,
            topLeft = Offset(x, at.y + frame.height * 0.1f + i * 5.dp.toPx()),
            size = Size(frame.width * share, line),
            cornerRadius = CornerRadius(line / 2f),
        )
    }
}

private enum class ProfileStep { LIST, SAVE, ACTIONS }

/** Car profiles: pick one to load or delete, or save the current settings under a name. Closes through [onClose]. */
@Composable
private fun CarProfilesFlow(onClose: () -> Unit) {
    val context = LocalContext.current
    var step by remember { mutableStateOf(ProfileStep.LIST) }
    var picked by remember { mutableStateOf("") }
    val profiles = remember(step) { CarProfiles.listProfiles(context) }
    when (step) {
        ProfileStep.LIST -> {
            LaunchedEffect(Unit) { ActivityLog.dialog("car_profiles") }
            ProfilesDialog(
                title = stringResource(R.string.profiles_title),
                onCancel = {
                    ActivityLog.dialog("car_profiles", "cancel")
                    onClose()
                },
                dismissLabel = stringResource(R.string.profiles_close),
                onDismiss = {
                    ActivityLog.dialog("car_profiles", "close")
                    onClose()
                },
            ) {
                profiles.forEachIndexed { index, name ->
                    // The names are typed text, so the log gets the position only.
                    DialogRow(name, "advanced.profile${index + 1}") {
                        ActivityLog.dialog("car_profiles", "profile${index + 1}")
                        picked = name
                        step = ProfileStep.ACTIONS
                    }
                }
                DialogRow(stringResource(R.string.profiles_save_new), "advanced.profile_save_new") {
                    ActivityLog.dialog("car_profiles", "save_new")
                    step = ProfileStep.SAVE
                }
            }
        }
        ProfileStep.SAVE -> SaveProfileDialog(
            onSave = { name ->
                if (name.isNotEmpty()) {
                    CarProfiles.saveProfile(context, name)
                    Toast.makeText(context, context.getString(R.string.profiles_saved, name), Toast.LENGTH_SHORT).show()
                }
                onClose()
            },
            onCancel = onClose,
        )
        ProfileStep.ACTIONS -> {
            LaunchedEffect(Unit) { ActivityLog.dialog("profile_actions") }
            ProfilesDialog(
                title = picked,
                onCancel = {
                    ActivityLog.dialog("profile_actions", "cancel")
                    onClose()
                },
                dismissLabel = stringResource(R.string.profiles_cancel),
                onDismiss = {
                    ActivityLog.dialog("profile_actions", "cancel")
                    onClose()
                },
            ) {
                DialogRow(stringResource(R.string.profiles_load), "advanced.profile_load") {
                    ActivityLog.dialog("profile_actions", "load")
                    ActivityLog.withSettingSource("car profile") { CarProfiles.loadProfile(context, picked) }
                    Toast.makeText(context, context.getString(R.string.settings_profile_loaded, picked), Toast.LENGTH_SHORT).show()
                    onClose()
                }
                DialogRow(stringResource(R.string.profiles_delete), "advanced.profile_delete") {
                    ActivityLog.dialog("profile_actions", "delete")
                    CarProfiles.deleteProfile(context, picked)
                    Toast.makeText(context, context.getString(R.string.profiles_deleted, picked), Toast.LENGTH_SHORT).show()
                    onClose()
                }
            }
        }
    }
}

@Composable
private fun ProfilesDialog(
    title: String,
    onCancel: () -> Unit,
    dismissLabel: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Text,
        title = { Text(title) },
        text = { Column { content() } },
        confirmButton = {
            TextButton(onClick = tracked("advanced.profiles_dismiss", action = onDismiss)) { Text(dismissLabel, color = Dash.Text) }
        },
    )
}

@Composable
private fun DialogRow(label: String, log: String, onClick: () -> Unit) {
    Text(
        label,
        color = Dash.Text,
        fontSize = 16.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = tracked(log, action = onClick))
            .padding(horizontal = 4.dp, vertical = 14.dp),
    )
}

@Composable
private fun SaveProfileDialog(onSave: (String) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { ActivityLog.dialog("save_profile") }
    AlertDialog(
        onDismissRequest = {
            ActivityLog.dialog("save_profile", "cancel")
            onCancel()
        },
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Text,
        title = { Text(stringResource(R.string.profiles_save_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_PROFILE_NAME) }, // tap logged by Save and Cancel; typed text is never logged
                placeholder = { Text(stringResource(R.string.profiles_name_hint), color = Dash.Muted) },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Done),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Dash.Text,
                    unfocusedTextColor = Dash.Text,
                    focusedBorderColor = Dash.Text,
                    unfocusedBorderColor = Dash.Dim,
                    cursorColor = Dash.Text,
                ),
            )
        },
        confirmButton = {
            // Typed text is personal, so only its length goes to the log.
            TextButton(onClick = tracked("advanced.profile_save", "name_length=${name.trim().length}") { onSave(name.trim()) }) {
                Text(stringResource(R.string.profiles_save), color = Dash.Text)
            }
        },
        dismissButton = {
            TextButton(onClick = tracked("advanced.profile_save_cancel", action = onCancel)) {
                Text(stringResource(R.string.profiles_cancel), color = Dash.Secondary)
            }
        },
    )
}

private const val MAX_PROFILE_NAME = 40
