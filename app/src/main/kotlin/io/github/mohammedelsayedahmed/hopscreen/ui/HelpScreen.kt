package io.github.mohammedelsayedahmed.hopscreen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash

@Composable
fun HelpScreen(onBack: () -> Unit, onRunSetup: () -> Unit) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.help), "help", onBack) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(8.dp))
            HelpCard(R.string.help_linked_q, R.string.help_linked_a, showMenu = false)
            HelpCard(R.string.help_blank_q, R.string.help_blank_a, showMenu = true)
            HelpCard(R.string.help_tap_q, R.string.help_tap_a, showMenu = true)
            HelpCard(R.string.help_ask_q, R.string.help_ask_a, showMenu = false)
            Spacer(Modifier.height(12.dp))
            SecondaryButton(stringResource(R.string.help_setup_again), "help.run_setup_again", {
                AppSettings.setSetupComplete(context, false)
                AppSettings.setDevModeConfirmed(context, false)
                onRunSetup()
            })
        }
    }
}

@Composable
private fun HelpCard(question: Int, answer: Int, showMenu: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(CardShape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, CardShape)
            .padding(20.dp),
    ) {
        Text(
            stringResource(question),
            color = Dash.Text,
            fontSize = 17.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Text(stringResource(answer), color = Dash.Secondary, fontSize = 15.sp, lineHeight = 22.sp)
        if (showMenu) {
            Spacer(Modifier.height(16.dp))
            MenuHint(stringResource(R.string.menu_start_server))
        }
    }
}
