package io.github.mohammedelsayedahmed.hopscreen.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.CarTests
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash

/** The checklist for a test in a parked car (#219). The tests are in [CarTests.ALL]. */
@Composable
fun CarTestScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.dev_cartest), "devtools.car_test", onBack) {
        settingsTick().intValue // redraw when an answer changes

        Text(
            stringResource(R.string.dev_cartest_note),
            color = Dash.Secondary,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        CarTests.ALL.forEach { test ->
            val answer = CarTests.answer(context, test)
            SettingBlock(stringResource(test.title), stringResource(test.how), heading = true) {
                ChoiceCard(
                    test.results.map { ChoiceItem(it.id, stringResource(it.text)) },
                    test.results.indexOfFirst { it.id == answer },
                    "devtools.car_test.${test.id}",
                ) { CarTests.setAnswer(context, test, test.results[it]) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            PrimaryButton(stringResource(R.string.home_send_logs), "devtools.car_test.send_logs", rememberSendLogs())
            DashLink(stringResource(R.string.dev_cartest_clear), "devtools.car_test.clear") {
                CarTests.clear(context)
                Toast.makeText(context, R.string.dev_cartest_cleared, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
