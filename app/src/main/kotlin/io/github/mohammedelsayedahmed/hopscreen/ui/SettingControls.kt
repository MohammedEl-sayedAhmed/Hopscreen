package io.github.mohammedelsayedahmed.hopscreen.ui

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AaReconnectBus
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash

// The controls of the Advanced screens. Every control that takes a tap names the tap in the activity log.

/** One choice of a [SegmentedBar]. [log] is its stable name in the activity log. */
class Opt(val log: String, val label: String)

/** One choice of a [ChoiceCard]: a title, an optional line of help, and an optional small picture. */
class ChoiceItem(val log: String, val title: String, val body: String? = null, val picture: (@Composable () -> Unit)? = null)

/** A label reads in its own script's direction but stays on the screen's start side. */
@Composable
private fun ownStyle(): TextStyle {
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
    return LocalTextStyle.current.merge(TextStyle(textDirection = TextDirection.Content, textAlign = side))
}

/**
 * A titled block: the title, a line of help, then the control. [inset] is the side margin.
 * With [heading], a screen reader can jump from title to title.
 */
@Composable
fun SettingBlock(
    title: String,
    summary: String? = null,
    inset: Dp = 24.dp,
    heading: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 12.dp)) {
        Text(
            title, color = Dash.Text, fontSize = 16.sp, style = ownStyle(),
            modifier = Modifier.fillMaxWidth().then(if (heading) Modifier.semantics { heading() } else Modifier),
        )
        if (summary != null) {
            Text(summary, color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp, style = ownStyle(), modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

/**
 * A short list shown as one bar, the chosen part filled. No dialog. The chosen part also gets a check mark,
 * but not in a bar of more than three: there it leaves too little room for the label. Such a bar also has
 * thinner edges, so that no label breaks on a narrow phone with large text.
 */
@Composable
fun SegmentedBar(options: List<Opt>, selected: Int, log: String, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(PillShape).border(1.dp, Dash.Dim, PillShape).selectableGroup()) {
        options.forEachIndexed { index, option ->
            val on = index == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .background(if (on) Dash.Text else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = tracked("$log.${option.log}") { onSelect(index) })
                    .padding(horizontal = if (options.size <= 3) 8.dp else 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (on && options.size <= 3) Icon(Icons.Rounded.Check, contentDescription = null, tint = Dash.Background, modifier = Modifier.size(16.dp))
                    Text(
                        option.label,
                        color = if (on) Dash.Background else Dash.Text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** A card of choices with a radio mark each, the chosen one marked. No dialog. */
@Composable
fun ChoiceCard(items: List<ChoiceItem>, selected: Int, log: String, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(CardShape).background(Dash.Tile).border(1.dp, Dash.TileBorder, CardShape).selectableGroup()) {
        items.forEachIndexed { index, item ->
            if (index > 0) RowDivider(start = 16.dp)
            val on = index == selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (item.body == null) 56.dp else 64.dp)
                    .selectable(selected = on, role = Role.RadioButton, onClick = tracked("$log.${item.log}") { onSelect(index) })
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item.picture?.invoke()
                Column(Modifier.weight(1f)) {
                    Text(item.title, color = Dash.Text, fontSize = 15.sp, style = ownStyle(), modifier = Modifier.fillMaxWidth())
                    if (item.body != null) {
                        Text(item.body, color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp, style = ownStyle(), modifier = Modifier.fillMaxWidth())
                    }
                }
                RadioButton(
                    selected = on,
                    onClick = null, // tap logged by the row
                    colors = RadioButtonDefaults.colors(selectedColor = Dash.Text, unselectedColor = Dash.Secondary),
                )
            }
        }
    }
}

/** A row with a switch. The whole row takes the tap. */
@Composable
fun SwitchRow(title: String, summary: String?, checked: Boolean, log: String, enabled: Boolean = true, start: Dp = 20.dp, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = { on -> ActivityLog.tap(log, "on=$on"); onChange(on) })
            .padding(start = start, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Dash.Text, fontSize = 16.sp, style = ownStyle(), modifier = Modifier.fillMaxWidth())
            if (summary != null) {
                Text(summary, color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp, style = ownStyle(), modifier = Modifier.fillMaxWidth())
            }
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled) // tap logged by the row
    }
}

/** A row that opens something, with an arrow at the end. */
@Composable
fun ChevronRow(title: String, summary: String?, log: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = tracked(log, action = onClick))
            .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Dash.Text, fontSize = 16.sp, style = ownStyle(), modifier = Modifier.fillMaxWidth())
            if (summary != null) {
                Text(summary, color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp, style = ownStyle(), modifier = Modifier.fillMaxWidth())
            }
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Dash.Muted)
    }
}

/**
 * A field for a whole number. The value is saved when the keyboard's Done key is pressed or the
 * field loses focus, not on each key, so a half-typed number is never saved. A number outside
 * [range] is moved to its edge; text that is not a number goes back to [value].
 */
@Composable
fun NumberField(
    value: String,
    label: String,
    range: IntRange,
    log: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String? = null,
    onCommit: (String) -> Unit,
) {
    TypedField(
        value, label, log, modifier, enabled, placeholder, KeyboardType.Number,
        typed = { it.filter(Char::isDigit).take(6) },
        read = { AppSettings.parseNumber(it, range)?.toString() },
        onCommit = onCommit,
    )
}

/**
 * A field for one short value. The value is saved when the keyboard's Done key is pressed or the field loses
 * focus, not on each key, so a half-typed value is never saved. [typed] keeps the characters that the field takes.
 * [read] gives the text to save and to show, or null for a text that is no value: the field then goes back to
 * [value]. Only the name [log] reaches the activity log, never the text.
 */
@Composable
fun TypedField(
    value: String,
    label: String,
    log: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    typed: (String) -> String,
    read: (String) -> String?,
    onCommit: (String) -> Unit,
) {
    var text by remember(value) { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    val commit = {
        val known = read(text)
        if (known == null) {
            text = value
        } else {
            text = known
            if (text != value) {
                ActivityLog.tap(log)
                onCommit(text)
            }
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = typed(it) }, // tap logged by the commit
        modifier = modifier.onFocusChanged {
            if (focused && !it.isFocused) commit()
            focused = it.isFocused
        },
        enabled = enabled,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = Dash.Muted) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Dash.Text,
            unfocusedTextColor = Dash.Text,
            disabledTextColor = Dash.Muted,
            focusedBorderColor = Dash.Text,
            unfocusedBorderColor = Dash.Dim,
            disabledBorderColor = Dash.TileBorder,
            focusedLabelColor = Dash.Secondary,
            unfocusedLabelColor = Dash.Muted,
            disabledLabelColor = Dash.Muted,
            cursorColor = Dash.Text,
        ),
    )
}

/** A counter that changes each time a stored setting changes, so a screen that reads settings redraws. */
@Composable
fun settingsTick(): MutableIntState {
    val context = LocalContext.current
    val tick = remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val prefs = AppSettings.sharedPreferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick.intValue++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return tick
}

/**
 * Reconnects Android Auto when a setting that it was asked for at the start changes. One change
 * can write two keys, so the reconnect waits a moment and runs once. A change made while no
 * session runs does nothing: the next session reads it.
 */
@Composable
fun ReconnectOnVideoChange() {
    val context = LocalContext.current.applicationContext
    DisposableEffect(context) {
        val prefs = AppSettings.sharedPreferences(context)
        val handler = Handler(Looper.getMainLooper())
        val reconnect = Runnable {
            AaReconnectBus.onVideoSettingsChanged?.let { reconnectNow ->
                Toast.makeText(context, R.string.adv_reconnecting, Toast.LENGTH_SHORT).show()
                reconnectNow()
            }
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (AaReconnectBus.reconnectsFor(key)) {
                handler.removeCallbacks(reconnect)
                handler.postDelayed(reconnect, RECONNECT_DELAY_MS)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        // A change just before the screen closes still reconnects: the callback is left to run.
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

private const val RECONNECT_DELAY_MS = 400L
