package io.github.mohammedelsayedahmed.hopscreen.ui

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash

/** Shape tokens: cards and groups, small parts, and the pill of every button. */
internal val CardShape = RoundedCornerShape(20.dp)
internal val SmallShape = RoundedCornerShape(8.dp)
internal val PillShape = RoundedCornerShape(50)

enum class Chip { ON, OFF, ALERT }

/**
 * One part of the link (server, link, car) on Home. On: filled. Off: a hairline only.
 * Needs the driver: solid text colour, as the mono palette has no warning colour.
 * The state is also read out, so it does not depend on the fill alone.
 */
@Composable
fun StatusChip(icon: Painter, label: String, chip: Chip, state: String) {
    val (fill, ink) = when (chip) {
        Chip.ON -> Dash.Raised to Dash.Text
        Chip.OFF -> null to Dash.Muted
        Chip.ALERT -> Dash.Text to Dash.Background
    }
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .clip(SmallShape)
            .then(if (fill != null) Modifier.background(fill) else Modifier.border(1.dp, Dash.TileBorder, SmallShape))
            .semantics(mergeDescendants = true) { stateDescription = state }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
        Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * The main action on a screen: a solid pill in the text colour. [log] is the stable name of the tap
 * in the activity log, for example `home.connect_wireless`.
 */
@Composable
fun PrimaryButton(text: String, log: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PillButton(text, log, onClick, modifier, filled = true)
}

/** A second full-width action, as a hairline pill. */
@Composable
fun SecondaryButton(text: String, log: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    PillButton(text, log, onClick, modifier, filled = false)
}

@Composable
private fun PillButton(text: String, log: String, onClick: () -> Unit, modifier: Modifier, filled: Boolean) {
    androidx.compose.foundation.layout.Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(PillShape)
            .then(if (filled) Modifier.background(Dash.Text) else Modifier.border(1.dp, Dash.Dim, PillShape))
            .clickable(role = Role.Button, onClick = tracked(log, action = onClick))
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (filled) Dash.Background else Dash.Text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

/** The quiet action under the main one. */
@Composable
fun DashLink(text: String, log: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text,
        color = Dash.Secondary,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(PillShape)
            .clickable(role = Role.Button, onClick = tracked(log, action = onClick))
            .padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

/** The author's name and the build, so every screenshot a user sends names its build. */
@Composable
fun Byline(modifier: Modifier = Modifier) {
    Text(
        BidiText.byline(
            stringResource(R.string.made_by),
            io.github.mohammedelsayedahmed.hopscreen.BuildConfig.VERSION_NAME,
            io.github.mohammedelsayedahmed.hopscreen.BuildConfig.GIT_SHA,
        ),
        modifier, color = Dash.Muted, fontSize = 11.sp, textAlign = TextAlign.Center,
    )
}

/** The logo mark and the name, as on the app icon. */
@Composable
fun Wordmark() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(R.drawable.ic_hop_mark), contentDescription = null, tint = Dash.Text, modifier = Modifier.size(20.dp))
        Text(stringResource(R.string.app_name), color = Dash.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** Wordmark and the settings gear. */
@Composable
fun DashTopBar(onOpenSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Wordmark()
        IconButton(onClick = tracked("home.settings", action = onOpenSettings)) {
            Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.settings), tint = Dash.Secondary)
        }
    }
}

/** A small grey label over a group of rows. */
@Composable
fun GroupLabel(text: String) {
    Text(text, color = Dash.Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 20.dp, bottom = 8.dp))
}

/** A card holding a few rows, split by hairlines. */
@Composable
fun DashGroup(inset: androidx.compose.ui.unit.Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = inset).clip(CardShape).background(Dash.Tile).border(1.dp, Dash.TileBorder, CardShape),
        content = content,
    )
}

/** The hairline between two rows of a [DashGroup]. */
@Composable
fun RowDivider(start: androidx.compose.ui.unit.Dp = 56.dp) {
    Spacer(Modifier.fillMaxWidth().padding(start = start).height(1.dp).background(Dash.TileBorder))
}
