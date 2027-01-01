package io.github.mohammedelsayedahmed.hopscreen.carui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AaReconnectBus
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.CarLook
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.UiSize
import io.github.mohammedelsayedahmed.hopscreen.ui.settingsTick

/** One choice of a row. [log] is its name in the log. */
private class Choice(val log: String, val label: String)

/**
 * The Settings page on the car's screen (#263, docs/car-screen.md): the size of Android Auto and the look. It stands in
 * the place of Home's cards, and the Home button of the bar is the way back.
 */
@Composable
internal fun SettingsPage() {
    val context = LocalContext.current
    val opened = remember { SystemClock.uptimeMillis() }
    settingsTick().intValue // redraw when a setting changes, also on the phone
    // The clock card of Home does this too, but it is gone now.
    FollowDayAndNight(rememberCarClock("d").time)
    Box(Modifier.fillMaxSize().background(CarUi.colors.ground), contentAlignment = AbsoluteAlignment.TopLeft) {
        Box(Modifier.at(HomeLayout.androidAuto(CarUi.units)).card()) {
            Column {
                val sizes = UiSize.entries
                val sizeNames = listOf(R.string.adv_ui_size_small, R.string.adv_ui_size_medium, R.string.adv_ui_size_large)
                SettingRow(
                    stringResource(R.string.car_size), stringResource(R.string.car_size_body), "car.settings.size", opened,
                    sizes.mapIndexed { i, size -> Choice(size.stored, stringResource(sizeNames[i])) },
                    // A number that was typed on the phone is none of the three.
                    selected = AppSettings.sizeChoice(context).size?.ordinal,
                ) { AaReconnectBus.atNextConnection { AppSettings.setUiSize(context, sizes[it]) } }
                val looks = CarLook.entries
                val lookNames = listOf(R.string.adv_auto, R.string.car_look_day, R.string.car_look_night)
                SettingRow(
                    stringResource(R.string.car_look), stringResource(R.string.car_look_body), "car.settings.look", opened,
                    looks.mapIndexed { i, look -> Choice(look.stored, stringResource(lookNames[i])) },
                    selected = AppSettings.carLook(context).ordinal,
                ) { NightMode.choose(context, looks[it]) }
            }
            // On the edge between the two rows, so that each row keeps its height.
            Spacer(
                Modifier.align(Alignment.Center).fillMaxWidth().padding(start = ROW_START.dp, end = ROW_END.dp)
                    .height(2.dp).background(CarUi.colors.track),
            )
        }
    }
}

/**
 * A row with its choices. For a screen reader, the row is the group of its radio buttons. Just after the page [opened],
 * a choice does nothing: "Night" lies partly where the Settings card was, so a double tap on the card could reach it.
 */
@Composable
private fun SettingRow(
    title: String, body: String, log: String, opened: Long, choices: List<Choice>, selected: Int?, onSelect: (Int) -> Unit,
) {
    val colors = CarUi.colors
    Row(
        Modifier.fillMaxWidth().height(340.dp).selectableGroup().padding(start = ROW_START.dp, end = ROW_END.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CarText(title, CarType.title(44f).copy(fontWeight = FontWeight.SemiBold), colors.text)
            CarText(body, CarType.text(32f), colors.text2)
        }
        Row(Modifier.clip(RoundedCornerShape(36.dp)).background(colors.raised).padding(8.dp)) {
            choices.forEachIndexed { i, choice ->
                ChoiceButton(choice.label, i == selected) {
                    val tooEarly = SystemClock.uptimeMillis() - opened < NO_CHOICE_MS
                    ActivityLog.tap("$log.${choice.log}", if (tooEarly) "too early, does nothing" else "")
                    if (!tooEarly) onSelect(i)
                }
            }
        }
    }
}

@Composable
private fun ChoiceButton(label: String, on: Boolean, onTap: () -> Unit) {
    val colors = CarUi.colors
    val color = if (on) colors.onInk else colors.text
    val touches = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(CarUi.units.pick(208, 164).dp, 112.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(pressedColor(if (on) colors.ink else colors.raised, color, touches))
            .selectable(on, touches, indication = null, role = Role.RadioButton, onClick = onTap) // tap logged by SettingRow
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarText(label, CarType.label(36f), color, align = TextAlign.Center)
    }
}

/** The space beside the texts and beside the choices. */
private const val ROW_START = 56
private const val ROW_END = 48

/** Longer than the time between the two taps of a double tap. */
private const val NO_CHOICE_MS = 500L
