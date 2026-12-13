package io.github.mohammedelsayedahmed.hopscreen.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.connection.isCarSessionActive
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import io.github.mohammedelsayedahmed.hopscreen.usage.Usage

/** The rules of the first-start notice of the usage counts (AgDR-0019, #166). Pure, so a unit test checks them. */
object UsageNoticeRules {

    /** The website, as `site/build.py` names it. */
    const val SITE = "https://mohammedel-sayedahmed.github.io/Hopscreen/"

    /**
     * True when the notice shows: the build may send ([available]), the user has not closed the notice yet
     * ([counts] is null), and no car session runs. During a session it waits until the app is in front with none.
     */
    fun show(available: Boolean, counts: Boolean?, sessionActive: Boolean): Boolean =
        available && counts == null && !sessionActive

    /** The privacy page of the website in the app's [language]: Arabic has its own page, every other language gets English. */
    fun privacyUrl(language: String): String = if (language == "ar") "${SITE}ar/privacy/" else "${SITE}privacy/"
}

/**
 * The links start where the text starts. Each word fills the row, so a short word ("Less", "أقل") is not centred in
 * the 48 dp touch target, and the whole row takes the tap.
 */
private val LinkPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp)

/** The usage counts switch: null until the user closes the notice. The notice and the Settings row read it here. */
@Composable
internal fun rememberUsageCounts(): Boolean? {
    val context = LocalContext.current
    var value by remember { mutableStateOf(AppSettings.usageCounts(context)) }
    DisposableEffect(Unit) {
        val stop = AppSettings.watchUsageCounts(context) { value = it }
        value = AppSettings.usageCounts(context) // a change before the watch started
        onDispose { stop() }
    }
    return value
}

/**
 * The one notice of the usage counts, over any screen. It closes only with "OK", which turns the counts on; the
 * switch in Settings, Privacy turns them off. A build without a key that it may send with shows nothing.
 */
@Composable
fun UsageNotice() {
    val counts = rememberUsageCounts()
    val snapshot = rememberConnection()
    if (!UsageNoticeRules.show(Usage.available, counts, isCarSessionActive(snapshot))) return
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val language = LocalConfiguration.current.locales[0].language
    var details by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { ActivityLog.dialog("usage_notice") }
    AlertDialog(
        onDismissRequest = {}, // only "OK" closes it
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Secondary,
        title = { Text(stringResource(R.string.usage_notice_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.usage_notice_text))
                TextButton(onClick = tracked("usage_notice.details", "open=${!details}") { details = !details }, contentPadding = LinkPadding) {
                    Text(
                        stringResource(if (details) R.string.usage_notice_details_hide else R.string.usage_notice_details_show),
                        color = Dash.Text, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (details) Text(stringResource(R.string.usage_notice_details))
                TextButton(onClick = tracked("usage_notice.privacy") { runCatching { uriHandler.openUri(UsageNoticeRules.privacyUrl(language)) } }, contentPadding = LinkPadding) {
                    Text(stringResource(R.string.usage_notice_privacy), color = Dash.Text, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(onClick = tracked("usage_notice.ok") {
                ActivityLog.dialog("usage_notice", "ok")
                AppSettings.setUsageCounts(context, true)
                Usage.countsOn() // the install count is due now, and the first look at the exits
            }) { Text(stringResource(R.string.usage_notice_ok), color = Dash.Text, fontWeight = FontWeight.Medium) }
        },
    )
}
