package io.github.mohammedelsayedahmed.hopscreen.carui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.NightMode
import io.github.mohammedelsayedahmed.hopscreen.prayer.NextPrayer
import io.github.mohammedelsayedahmed.hopscreen.prayer.Prayer
import io.github.mohammedelsayedahmed.hopscreen.prayer.PrayerTimes
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.video.CarClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

/**
 * What the clock card says about the next prayer: its name, its [time] in the form of the clock beside it, and the
 * time left as [hours] and [minutes]. Both are 0 in the minute of the prayer itself.
 */
internal data class PrayerLine(val prayer: Prayer, val time: String, val hours: Int, val minutes: Int) {
    companion object {
        /** [zone] is the one of the phone's clock, also when the place lies in another one. */
        fun of(next: NextPrayer, zone: ZoneId, hour24: Boolean): PrayerLine {
            val at = next.at.atZone(zone)
            return PrayerLine(next.prayer, CarClock.time(at.hour, at.minute, hour24), (next.minutesLeft / 60).toInt(), (next.minutesLeft % 60).toInt())
        }
    }
}

/** The sizes of the prayer in one of its places on the clock card (docs/car-screen.md). */
internal data class PrayerSizes(val icon: Int, val name: Float, val arabicName: Float, val left: Float, val gap: Int) {
    companion object {
        /** Beside the clock, while no widget is chosen. */
        fun besideClock(units: CarUnits) = units.pick(PrayerSizes(66, 54f, 50f, 36f, 20), PrayerSizes(48, 36f, 36f, 28f, 12))

        /** Under the widget box (#262). A [flat] box leaves more room. The sheet gives Arabic no size of its own here. */
        fun underBox(units: CarUnits, flat: Boolean) =
            if (flat) units.pick(PrayerSizes(68, 48f, 48f, 34f, 20), PrayerSizes(48, 34f, 34f, 28f, 12))
            else units.pick(PrayerSizes(60, 44f, 44f, 32f, 20), PrayerSizes(44, 32f, 32f, 28f, 12))
    }
}

/** What the clock card shows in one minute. [widget] is the phone's widget that the driver chose (#262), while the phone has it. */
internal class ClockFace(val clock: CarClock, val prayer: PrayerLine?, val widget: HomeWidget.Hosted? = null)

/**
 * The next prayer for each new [clock]: it has no timer of its own. Both change together, so a new minute is one new
 * picture for the car. It goes on while Android Auto covers Home: so the place is as new as it can be when the phone locks.
 */
@Composable
internal fun rememberClockFace(clock: CarClock): ClockFace {
    val context = LocalContext.current
    var face by remember { mutableStateOf(ClockFace(clock, null)) }
    // The settings are read again each minute, so a change on the phone shows without a new connection.
    LaunchedEffect(clock) { face = withContext(Dispatchers.Default) { ClockFace(clock, lineNow(context), HomeWidget.hosted(context)) } }
    return face
}

/** Nothing shows while the driver has the prayer times off or the phone knows no place, and then it takes no room either. */
@Composable
internal fun NextPrayerLine(line: PrayerLine?, sizes: PrayerSizes, modifier: Modifier = Modifier) {
    val shown = line ?: return
    val colors = CarUi.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_mosque), contentDescription = null, Modifier.size(sizes.icon.dp), colorFilter = ColorFilter.tint(colors.text))
        Spacer(Modifier.width(sizes.gap.dp))
        Column {
            val size = if (arabic()) sizes.arabicName else sizes.name
            CarText("${stringResource(shown.prayer.label)} ${shown.time}", CarType.title(size).copy(fontWeight = FontWeight.SemiBold), colors.text)
            CarText(timeLeft(shown), CarType.text(sizes.left), colors.text2)
        }
    }
}

/** No log line gets the place or a time. The place is only in the app's memory ([PrayerPlace]). */
private fun lineNow(context: Context): PrayerLine? {
    val place = PrayerPlace.shared.read(on = { AppSettings.carHomePrayer(context) }) {
        NightMode.lastLocation(context)?.let { GeoPlace(it.latitude, it.longitude) }
    } ?: return null
    val next = PrayerTimes.next(
        Instant.now(), place.latitude, place.longitude, AppSettings.prayerMethod(context), AppSettings.prayerAsrRule(context),
    ) ?: return null
    return PrayerLine.of(next, ZoneId.systemDefault(), DateFormat.is24HourFormat(context))
}

@Composable
@ReadOnlyComposable
private fun arabic() = LocalConfiguration.current.locales[0].language == "ar"

/** "in 1 h 32 min". The numbers go in as text, so they are Latin digits on every phone. */
@Composable
private fun timeLeft(line: PrayerLine): String {
    val hours = if (line.hours > 0) pluralStringResource(R.plurals.car_prayer_hours, line.hours, line.hours.toString()) else null
    val minutes = if (line.minutes > 0) pluralStringResource(R.plurals.car_prayer_minutes, line.minutes, line.minutes.toString()) else null
    return when {
        hours != null && minutes != null -> stringResource(R.string.car_prayer_in_both, hours, minutes)
        hours != null || minutes != null -> stringResource(R.string.car_prayer_in, hours ?: minutes.orEmpty())
        else -> stringResource(R.string.car_prayer_now)
    }
}

private val Prayer.label: Int
    get() = when (this) {
        Prayer.FAJR -> R.string.prayer_fajr
        Prayer.DHUHR -> R.string.prayer_dhuhr
        Prayer.ASR -> R.string.prayer_asr
        Prayer.MAGHRIB -> R.string.prayer_maghrib
        Prayer.ISHA -> R.string.prayer_isha
    }
