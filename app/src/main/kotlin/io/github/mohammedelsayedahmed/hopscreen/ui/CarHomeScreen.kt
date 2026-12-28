package io.github.mohammedelsayedahmed.hopscreen.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Resources
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.carui.PrayerPlace
import io.github.mohammedelsayedahmed.hopscreen.drive.TripCost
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

/** What Home shows on the car's screen (docs/car-screen.md). The car reads a change at its next minute. */
@Composable
fun CarHomeScreen(onBack: () -> Unit) {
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
        TripCostBlock()
    }
}

/**
 * The two numbers for the cost of a trip, and the name of the currency (#261). The card with the speed has no
 * switch: it is a part of Home. The numbers stay out of every log, so each field tells the activity log its name only.
 */
@Composable
private fun TripCostBlock() {
    val context = LocalContext.current
    // Android takes the speed out of a rough location, so the card needs the precise one.
    if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        Text(
            stringResource(R.string.car_home_no_precise_location),
            color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 10.dp),
        )
    }
    SettingBlock(stringResource(R.string.car_home_cost), stringResource(R.string.car_home_cost_body)) {
        // An empty field takes the number away, and the card then shows no cost.
        fun number(max: Double): (String) -> String? = { if (it.isBlank()) "" else TripCost.parse(it, max)?.let(TripCost::stored) }
        val digits: (String) -> String = { it.filter { c -> c.isDigit() || c in DECIMAL_SIGNS }.take(9) }
        TypedField(
            AppSettings.fuelUse(context)?.let(TripCost::stored).orEmpty(), stringResource(R.string.car_home_fuel_use), "car_home.fuel_use",
            Modifier.fillMaxWidth(), keyboard = KeyboardType.Decimal, typed = digits, read = number(TripCost.MAX_FUEL_USE),
        ) { AppSettings.setFuelUse(context, it) }
        TypedField(
            AppSettings.fuelPrice(context)?.let(TripCost::stored).orEmpty(), stringResource(R.string.car_home_fuel_price), "car_home.fuel_price",
            Modifier.fillMaxWidth().padding(top = 12.dp), keyboard = KeyboardType.Decimal, typed = digits, read = number(TripCost.MAX_PRICE),
        ) { AppSettings.setFuelPrice(context, it) }
        // The field shows the name in use: the driver's own, or else the currency of the phone's region.
        val page = LocalConfiguration.current.locales[0]
        val region = Resources.getSystem().configuration.locales[0]
        val regional = TripCost.currencyName("", region, page)
        TypedField(
            TripCost.currencyName(AppSettings.tripCurrency(context), region, page), stringResource(R.string.car_home_currency), "car_home.currency",
            Modifier.fillMaxWidth().padding(top = 12.dp), typed = { it.take(TripCost.MAX_CURRENCY_NAME) }, read = { it.trim() },
        ) { AppSettings.setTripCurrency(context, if (it == regional) "" else it) }
    }
}

/** The decimal signs of the Latin and the Arabic keyboard. */
private const val DECIMAL_SIGNS = ".,\u066B\u060C"
