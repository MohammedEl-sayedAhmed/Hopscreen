package io.github.mohammedelsayedahmed.hopscreen.ui

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import io.github.mohammedelsayedahmed.hopscreen.update.AppUpdates
import io.github.mohammedelsayedahmed.hopscreen.usage.Usage

/** Page with a back arrow and a large title, as in the phone's own settings; Settings, Help, About and Nearby cars share it. */
@Composable
fun SubScreen(title: String, name: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize().background(Dash.Background), color = Color.Transparent, contentColor = Dash.Text) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp), contentAlignment = Alignment.CenterStart) {
                IconButton(onClick = tracked("$name.back", action = onBack)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back), tint = Dash.Text)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(
                    title,
                    color = Dash.Text,
                    fontSize = 32.sp,
                    lineHeight = 40.sp,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp).semantics { heading() },
                )
                content()
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onHelp: () -> Unit, onAbout: () -> Unit, onAdvanced: () -> Unit, onCarHome: () -> Unit) {
    SubScreen(stringResource(R.string.settings), "settings", onBack) {
        WirelessCarGroup()
        CarScreenGroup(onCarHome)
        PrivacyGroup()
        GroupLabel(stringResource(R.string.settings_group_app))
        DashGroup {
            // The "Check for updates" row exists only in the GitHub flavor (AppUpdates).
            AppUpdates.SettingsRow()
            SettingsRow("settings.help", painterResource(R.drawable.ic_help), stringResource(R.string.help), onClick = onHelp)
            RowDivider()
            SettingsRow("settings.about", rememberVectorPainter(Icons.Outlined.Info), stringResource(R.string.settings_about), onClick = onAbout)
        }
        GroupLabel(stringResource(R.string.settings_group_experts))
        DashGroup {
            SettingsRow("settings.advanced", painterResource(R.drawable.ic_tune), stringResource(R.string.settings_advanced), stringResource(R.string.settings_advanced_body), onClick = onAdvanced)
        }
        Byline(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp))
    }
}

/** The remembered car, with Forget; hidden when there is none. */
@Composable
private fun WirelessCarGroup() {
    val context = LocalContext.current
    var car by remember { mutableStateOf(AppSettings.wirelessCar(context)) }
    val name = car?.name ?: return
    GroupLabel(stringResource(R.string.nearby_your_car))
    DashGroup {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text(name, fontSize = 16.sp) },
            supportingContent = { Text(stringResource(R.string.settings_wireless_car), color = Dash.Muted) },
            leadingContent = { Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.Secondary) },
            trailingContent = {
                TextButton(onClick = tracked("settings.forget_car") {
                    AppSettings.setWirelessCar(context, null)
                    car = null
                }) { Text(stringResource(R.string.settings_forget), color = Dash.Text, fontWeight = FontWeight.Medium) }
            },
        )
    }
}

/**
 * What leaves the phone: the location the car may ask for (off until the owner turns it on), and the usage counts
 * (AgDR-0019). The counts row shows only in a build that may send them.
 */
@Composable
private fun PrivacyGroup() {
    val context = LocalContext.current
    var send by remember { mutableStateOf(AppSettings.sendLocationToCar(context)) }
    GroupLabel(stringResource(R.string.settings_group_privacy))
    DashGroup {
        SwitchRow(
            stringResource(R.string.settings_send_location), stringResource(R.string.settings_send_location_body),
            send, "settings.send_location",
        ) {
            AppSettings.setSendLocationToCar(context, it)
            send = it
        }
        if (Usage.available) {
            val counts = rememberUsageCounts() == true
            RowDivider(start = 20.dp) // the rows have no icon
            SwitchRow(
                stringResource(R.string.settings_usage_counts), stringResource(R.string.settings_usage_counts_body),
                counts, "settings.usage_counts",
            ) {
                AppSettings.setUsageCounts(context, it)
                // Off deletes the queue and the week counts and cancels job 3602; on looks at the exits and queues
                // what is due.
                if (it) Usage.countsOn() else Usage.forget()
            }
        }
    }
}

@Composable
internal fun SettingsRow(log: String, icon: Painter, label: String, supporting: String? = null, onClick: () -> Unit) {
    // Each label reads in its own script's direction but stays on the list's side.
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
    val own = TextStyle(textDirection = TextDirection.Content, textAlign = side)
    ListItem(
        headlineContent = { Text(label, fontSize = 16.sp, style = LocalTextStyle.current.merge(own)) },
        supportingContent = supporting?.let { { Text(it, color = Dash.Muted, fontSize = 13.sp, style = LocalTextStyle.current.merge(own)) } },
        leadingContent = { Icon(icon, contentDescription = null, tint = Dash.Secondary) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.heightIn(min = 56.dp).clickable(onClick = tracked(log, action = onClick)),
    )
}
