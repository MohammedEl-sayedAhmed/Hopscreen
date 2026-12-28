package io.github.mohammedelsayedahmed.hopscreen.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.carui.PrayerPlace
import io.github.mohammedelsayedahmed.hopscreen.prayer.AsrRule
import io.github.mohammedelsayedahmed.hopscreen.prayer.PrayerMethod
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings.CarLook
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash

/**
 * The row in Settings that opens [CarHomeScreen], and the look, which the car's own Settings page has too (#263). Both
 * exist only on the new car screen, so the group hides without it.
 */
@Composable
internal fun CarScreenGroup(onCarHome: () -> Unit) {
    val context = LocalContext.current
    if (!AppSettings.newCarScreen(context)) return
    settingsTick().intValue // redraw when the look changes in the car
    GroupLabel(stringResource(R.string.settings_group_car_screen))
    DashGroup {
        SettingsRow("settings.car_home", painterResource(R.drawable.ic_car), stringResource(R.string.car_home), stringResource(R.string.car_home_body), onClick = onCarHome)
        RowDivider(start = 20.dp)
        SettingBlock(stringResource(R.string.car_look), stringResource(R.string.car_look_body), inset = 20.dp) {
            val looks = CarLook.entries
            val labels = listOf(stringResource(R.string.adv_auto), stringResource(R.string.car_look_day), stringResource(R.string.car_look_night))
            SegmentedBar(looks.mapIndexed { i, look -> Opt(look.stored, labels[i]) }, AppSettings.carLook(context).ordinal, "settings.car_look") {
                NightMode.choose(context, looks[it])
            }
        }
    }
}

/** What Home shows on the car's screen (docs/car-screen.md). The car reads a change at its next minute. [onWidget] opens [CarWidgetScreen]. */
@Composable
fun CarHomeScreen(onBack: () -> Unit, onWidget: () -> Unit) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.car_home), "car_home", onBack) {
        settingsTick().intValue // redraw when a setting changes
        val prayer = AppSettings.carHomePrayer(context)
        DashGroup {
            SwitchRow(stringResource(R.string.car_home_prayer), stringResource(R.string.car_home_prayer_body), prayer, "car_home.prayer") {
                AppSettings.setCarHomePrayer(context, it)
                if (!it) PrayerPlace.shared.forget()
            }
        }
        Spacer(Modifier.height(12.dp))
        WeatherRow(onWidget)
        if (prayer) {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                Text(
                    stringResource(R.string.car_home_prayer_no_location),
                    color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 10.dp),
                )
            }
            // Every choice has the same name in the activity log: the method and the rule stay out of it (#258).
            SettingBlock(stringResource(R.string.car_home_prayer_method), stringResource(R.string.car_home_prayer_method_body)) {
                val methods = listOf(
                    PrayerMethod.EGYPT to (R.string.prayer_method_egypt to R.string.prayer_method_egypt_body),
                    PrayerMethod.UMM_AL_QURA to (R.string.prayer_method_umm_al_qura to R.string.prayer_method_umm_al_qura_body),
                    PrayerMethod.MWL to (R.string.prayer_method_mwl to R.string.prayer_method_mwl_body),
                    PrayerMethod.ISNA to (R.string.prayer_method_isna to R.string.prayer_method_isna_body),
                    PrayerMethod.KARACHI to (R.string.prayer_method_karachi to R.string.prayer_method_karachi_body),
                )
                val items = methods.map { (_, text) -> ChoiceItem("choice", stringResource(text.first), stringResource(text.second)) }
                ChoiceCard(items, methods.indexOfFirst { it.first == AppSettings.prayerMethod(context) }, "car_home.prayer_method") {
                    AppSettings.setPrayerMethod(context, methods[it].first)
                }
            }
            SettingBlock(stringResource(R.string.car_home_prayer_asr)) {
                val rules = AsrRule.entries
                val items = listOf(
                    ChoiceItem("choice", stringResource(R.string.prayer_asr_one), stringResource(R.string.prayer_asr_one_body)),
                    ChoiceItem("choice", stringResource(R.string.prayer_asr_two), stringResource(R.string.prayer_asr_two_body)),
                )
                ChoiceCard(items, AppSettings.prayerAsrRule(context).ordinal, "car_home.prayer_asr") { AppSettings.setPrayerAsrRule(context, rules[it]) }
            }
        }
    }
}
