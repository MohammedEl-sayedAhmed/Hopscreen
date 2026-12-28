package io.github.mohammedelsayedahmed.hopscreen.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AaPreviewActivity
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ConnectionDiagnosticsActivity
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import io.github.mohammedelsayedahmed.hopscreen.video.CarStatusPreviewActivity

/**
 * Hidden until About's version is tapped 7 times. Tools for testing without a car, and the
 * settings that only a test needs. Logs leave the phone only through "Send logs".
 */
@Composable
fun DeveloperToolsScreen(onBack: () -> Unit, onCarTest: () -> Unit) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.adv_dev), "advanced.developer", onBack) {
        ReconnectOnVideoChange()
        settingsTick().intValue // redraw when a setting changes

        GroupLabel(stringResource(R.string.dev_group_tools))
        DashGroup {
            ChevronRow(stringResource(R.string.dev_clear_logs), null, "devtools.clear_logs") {
                DiagnosticLogger.clearAll(context)
                Toast.makeText(context, R.string.dev_logs_cleared, Toast.LENGTH_SHORT).show()
            }
            RowDivider(start = 20.dp)
            ChevronRow(stringResource(R.string.dev_car_preview), stringResource(R.string.dev_car_preview_body), "devtools.car_preview") {
                context.startActivity(Intent(context, AaPreviewActivity::class.java))
            }
            RowDivider(start = 20.dp)
            SwitchRow(
                stringResource(R.string.dev_test_buttons), stringResource(R.string.dev_test_buttons_body),
                AppSettings.aaTestButtons(context), "devtools.test_buttons",
            ) { AppSettings.putBoolean(context, AppSettings.KEY_AA_TEST_BUTTONS, it) }
            RowDivider(start = 20.dp)
            ChevronRow(stringResource(R.string.dev_cartest), stringResource(R.string.dev_cartest_body), "devtools.car_test", onCarTest)
            RowDivider(start = 20.dp)
            ChevronRow(stringResource(R.string.dev_diagnostics), null, "devtools.connection_diagnostics") {
                context.startActivity(Intent(context, ConnectionDiagnosticsActivity::class.java))
            }
        }

        GroupLabel(stringResource(R.string.dev_group_pages))
        DashGroup {
            val pages = listOf(
                CarScreen.WAITING to R.string.dev_page_waiting,
                CarScreen.STARTING to R.string.dev_page_starting,
                CarScreen.NOT_RESPONDING to R.string.dev_page_not_responding,
                CarScreen.CLOSED to R.string.dev_page_closed,
            )
            pages.forEachIndexed { index, (screen, label) ->
                if (index > 0) RowDivider(start = 20.dp)
                ChevronRow(stringResource(label), null, "devtools.car_page_${screen.name.lowercase()}") { openCarPage(context, screen) }
            }
        }

        GroupLabel(stringResource(R.string.adv_sound))
        DashGroup {
            SwitchRow(
                stringResource(R.string.dev_late_bluetooth), null,
                AppSettings.lateBluetoothRepair(context), "devtools.late_bluetooth_repair",
            ) { AppSettings.putBoolean(context, AppSettings.KEY_LATE_BLUETOOTH_REPAIR, it) }
        }

        GroupLabel(stringResource(R.string.dev_group_picture))
        DashGroup {
            SwitchRow(
                stringResource(R.string.dev_new_car_screen), stringResource(R.string.dev_new_car_screen_body),
                AppSettings.newCarScreen(context), "devtools.new_car_screen",
            ) { AppSettings.putBoolean(context, AppSettings.KEY_NEW_CAR_SCREEN, it) }
            RowDivider(start = 20.dp)
            SwitchRow(
                stringResource(R.string.dev_aa_own_bar), stringResource(R.string.dev_aa_own_bar_body),
                AppSettings.aaOwnBar(context), "devtools.aa_own_bar", enabled = AppSettings.newCarScreen(context),
            ) { AppSettings.putBoolean(context, AppSettings.KEY_AA_OWN_BAR, it) }
            RowDivider(start = 20.dp)
            val custom = AppSettings.resolutionMode(context) == AppSettings.ResolutionMode.CUSTOM
            SwitchRow(
                stringResource(R.string.dev_custom_size), stringResource(R.string.dev_custom_size_body),
                custom, "devtools.custom_size",
            ) { AppSettings.putString(context, "video_resolution_mode", if (it) "custom" else "auto") }
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                NumberField(
                    value = AppSettings.string(context, "video_resolution_custom_width"),
                    label = stringResource(R.string.dev_width),
                    range = SIZE_RANGE,
                    log = "devtools.custom_width",
                    modifier = Modifier.weight(1f),
                    enabled = custom,
                    placeholder = "1920",
                ) { AppSettings.putString(context, "video_resolution_custom_width", it) }
                NumberField(
                    value = AppSettings.string(context, "video_resolution_custom_height"),
                    label = stringResource(R.string.dev_height),
                    range = SIZE_RANGE,
                    log = "devtools.custom_height",
                    modifier = Modifier.weight(1f),
                    enabled = custom,
                    placeholder = "720",
                ) { AppSettings.putString(context, "video_resolution_custom_height", it) }
            }
            RowDivider(start = 20.dp)
            SettingBlock(stringResource(R.string.dev_frame_rate), stringResource(R.string.dev_frame_rate_body), inset = 20.dp) {
                SegmentedBar(
                    listOf(Opt("30", stringResource(R.string.dev_fps_30)), Opt("60", stringResource(R.string.dev_fps_60))),
                    if (AppSettings.frameRateIs60(context)) 1 else 0,
                    "devtools.frame_rate",
                ) { AppSettings.putString(context, "video_frame_rate", if (it == 1) "60" else "30") }
            }
            RowDivider(start = 20.dp)
            SettingBlock(stringResource(R.string.dev_bitrate), stringResource(R.string.dev_bitrate_body), inset = 20.dp) {
                NumberField(
                    value = AppSettings.videoBitrateKbps(context).toString(),
                    label = stringResource(R.string.dev_kbps),
                    range = BITRATE_RANGE,
                    log = "devtools.bitrate",
                    modifier = Modifier.fillMaxWidth(),
                ) { AppSettings.putString(context, "video_bitrate_kbps", it) }
            }
        }

        GroupLabel(stringResource(R.string.dev_group_logging))
        DashGroup {
            SwitchRow(
                stringResource(R.string.dev_sniffer), stringResource(R.string.dev_sniffer_body),
                AppSettings.verboseLogging(context), "devtools.sniffer",
            ) { AppSettings.putBoolean(context, "debug_verbose_logging", it) }
            RowDivider(start = 20.dp)
            SwitchRow(
                stringResource(R.string.dev_overlay), stringResource(R.string.dev_overlay_body),
                AppSettings.debugOverlay(context), "devtools.overlay",
            ) { AppSettings.putBoolean(context, "debug_overlay", it) }
        }
    }
}

private fun openCarPage(context: Context, screen: CarScreen) {
    context.startActivity(
        Intent(context, CarStatusPreviewActivity::class.java).putExtra(CarStatusPreviewActivity.EXTRA_PAGE, screen.name),
    )
}

/** Widths and heights a custom size may take, in px. */
private val SIZE_RANGE = 320..7680

/** Video bitrates the field may take, in kbps. */
private val BITRATE_RANGE = 500..40000
