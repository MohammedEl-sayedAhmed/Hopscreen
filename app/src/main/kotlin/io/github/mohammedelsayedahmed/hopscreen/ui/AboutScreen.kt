package io.github.mohammedelsayedahmed.hopscreen.ui

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.BuildIdentity
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.LogoTile

private const val AUTHOR_URL = "https://github.com/MohammedEl-sayedAhmed"
private const val LICENSE_URL = "https://github.com/MohammedEl-sayedAhmed/Hopscreen/blob/main/LICENSE"
private const val SOURCE_URL = "https://github.com/MohammedEl-sayedAhmed/Hopscreen"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val unlock = remember { TapUnlock() }
    SubScreen(stringResource(R.string.settings_about), "about", onBack) {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // The app icon as it is on the home screen: the white mark on its near-black tile in both modes.
            Box(
                Modifier
                    .size(88.dp)
                    .background(LogoTile, RoundedCornerShape(22.dp))
                    .border(1.dp, Dash.TileBorder, RoundedCornerShape(22.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_hop_mark), contentDescription = null, tint = Color.White, modifier = Modifier.size(60.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.app_name), color = Dash.Text, fontSize = 24.sp)
            // 7 taps on the version open Developer tools (hidden until then).
            Text(
                stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                color = Dash.Muted,
                fontSize = 14.sp,
                modifier = Modifier
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = tracked("about.version") { onVersionTap(context, unlock) })
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            )
            val build = BuildIdentity.current
            val label = build.aboutLabel()
            Text(
                if (label == null) stringResource(R.string.about_build, build.aboutCommit())
                else stringResource(R.string.about_build_label, build.aboutCommit(), label),
                color = Dash.Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        DashGroup {
            LinkRow(stringResource(R.string.made_by), AUTHOR_URL, "about.author")
            RowDivider(start = 20.dp)
            LinkRow(stringResource(R.string.about_license), LICENSE_URL, "about.license")
            RowDivider(start = 20.dp)
            LinkRow(stringResource(R.string.about_source), SOURCE_URL, "about.source")
        }
    }
}

/** Counts a tap on the version. The 7th opens Developer tools for good. */
private fun onVersionTap(context: Context, unlock: TapUnlock) {
    if (AppSettings.developerToolsUnlocked(context)) {
        Toast.makeText(context, R.string.about_dev_already, Toast.LENGTH_SHORT).show()
        return
    }
    val left = unlock.tap(SystemClock.elapsedRealtime())
    when {
        left == 0 -> {
            AppSettings.setDeveloperToolsUnlocked(context)
            Toast.makeText(context, R.string.about_dev_on, Toast.LENGTH_LONG).show()
        }
        left <= TapUnlock.HINT_FROM ->
            Toast.makeText(context, context.resources.getQuantityString(R.plurals.about_dev_taps_left, left, left), Toast.LENGTH_SHORT).show()
    }
}

/** A row that opens [url] in the browser. */
@Composable
private fun LinkRow(label: String, url: String, log: String) {
    val uriHandler = LocalUriHandler.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = tracked(log) { runCatching { uriHandler.openUri(url) } })
            .padding(start = 20.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Dash.Text, fontSize = 16.sp, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Dash.Muted)
    }
}
