package io.github.mohammedelsayedahmed.hopscreen.carui

import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.drive.Drive
import io.github.mohammedelsayedahmed.hopscreen.drive.DriveNow
import io.github.mohammedelsayedahmed.hopscreen.drive.DriveReading
import io.github.mohammedelsayedahmed.hopscreen.drive.TripCost
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * The trip as the card writes it: the distance, the whole hours and the minutes after them, and the cost with the
 * name of its currency. [cost] is null without the two numbers of the driver.
 */
internal data class TripLines(val kilometres: String, val hours: Int, val minutes: Int, val cost: String?) {
    /** No log line gets the trip. */
    override fun toString() = "TripLines"

    companion object {
        /** [currency] can be empty: a region without a currency, and no name from the driver. */
        fun of(metres: Int, ms: Long, fuelUse: Double?, price: Double?, currency: String): TripLines {
            val (hours, minutes) = TripCost.hoursAndMinutes(ms)
            val cost = TripCost.of(metres, fuelUse, price)?.let { "$it $currency".trim() }
            return TripLines(TripCost.kilometres(metres), hours, minutes, cost)
        }
    }
}

/**
 * The card "Speed and trip" on Home (docs/car-screen.md, #261): the speed of the phone's GPS, and beside it the
 * distance, the time and the cost of this trip. Without a value the speed is "–". Without the location permission
 * the trip is gone too.
 */
@Composable
internal fun DriveCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val drive = remember(context) { Drive.of(context) }
    val now by drive.now.collectAsState()
    val units = CarUi.units
    val colors = CarUi.colors
    Row(modifier.card()) {
        Column(
            // The speed stands in the middle of the first 440 of the card (narrow 200). The trip starts at 416 (narrow 208).
            // On the narrow card, three digits fill the 200: they get a little smaller and keep 12 from the edge.
            Modifier.width(units.pick(416, 208).dp).fillMaxHeight().padding(start = units.pick(24, 12).dp, end = units.pick(0, 20).dp),
            verticalArrangement = Arrangement.spacedBy(units.pick(8, 6).dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val size = units.pick(156f, 112f)
            CarText(now.speedKmh?.toString() ?: NO_VALUE, CarType.digits(size), colors.text, Modifier.digitsLine(size), align = TextAlign.Center)
            CarText(stringResource(R.string.car_speed_unit), CarType.text(units.pick(34f, 28f)), colors.text2)
        }
        if (now.allowed && now.trip) {
            TripColumn(tripLines(context, drive, now), Modifier.fillMaxSize().padding(end = units.pick(20, 16).dp))
        }
    }
}

@Composable
private fun TripColumn(trip: TripLines, modifier: Modifier) {
    val units = CarUi.units
    val colors = CarUi.colors
    val value = CarType.title(units.pick(42f, 34f)).copy(fontWeight = FontWeight.SemiBold)
    // An Arabic line is higher by itself, so it gets no extra space.
    val gap = if (arabic()) 0 else units.pick(11, 8)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap.dp, Alignment.CenterVertically)) {
        CarText(stringResource(R.string.car_trip_title), CarType.text(units.pick(32f, 28f)), colors.text2)
        CarText(stringResource(R.string.car_trip_distance, trip.kilometres), value, colors.text)
        CarText(tripTime(trip), value, colors.text)
        if (trip.cost != null) CarText(stringResource(R.string.car_trip_cost, trip.cost), value, colors.text)
    }
}

/** "26 min", "3 h" or "3 h 5 min". The numbers go in as text, so they are Latin digits on every phone. */
@Composable
private fun tripTime(trip: TripLines): String = when {
    trip.hours == 0 -> stringResource(R.string.car_trip_minutes, trip.minutes.toString())
    trip.minutes == 0 -> stringResource(R.string.car_trip_hours, trip.hours.toString())
    else -> stringResource(R.string.car_trip_hours_minutes, trip.hours.toString(), trip.minutes.toString())
}

/**
 * The trip of now. The time is read again at each full minute of the trip and with each new distance, so the
 * lines of the card always fit each other. The two numbers of the driver are read with it, so a change on the
 * phone shows without a new connection. They stay in this call: no log line gets them.
 */
@Composable
private fun tripLines(context: Context, drive: DriveReading, now: DriveNow): TripLines {
    var minutes by remember(drive) { mutableLongStateOf(drive.tripMs() / MINUTE_MS) }
    LaunchedEffect(drive, now.trip, now.tripMetres) {
        while (true) {
            val ms = drive.tripMs()
            minutes = ms / MINUTE_MS
            delay(MINUTE_MS - ms % MINUTE_MS + 20)
        }
    }
    val page = LocalConfiguration.current.locales[0]
    return remember(now.tripMetres, minutes, page) {
        val currency = TripCost.currencyName(AppSettings.tripCurrency(context), phoneRegion(), page)
        TripLines.of(now.tripMetres, minutes * MINUTE_MS, AppSettings.fuelUse(context), AppSettings.fuelPrice(context), currency)
    }
}

/** The region of the phone, also when the driver chose another language for this app only. */
private fun phoneRegion(): Locale = Resources.getSystem().configuration.locales[0]

@Composable
private fun arabic() = LocalConfiguration.current.locales[0].language == "ar"

/** An en dash, as on the build sheet. */
private const val NO_VALUE = "–"
private const val MINUTE_MS = 60_000L
