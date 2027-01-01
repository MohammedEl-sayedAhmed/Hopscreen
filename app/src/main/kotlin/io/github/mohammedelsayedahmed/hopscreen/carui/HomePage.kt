package io.github.mohammedelsayedahmed.hopscreen.carui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.video.CarClock
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.util.Locale

/**
 * Hopscreen's own first page on the car's screen (docs/car-screen.md). [guide] is the state that the start guide
 * explains before Android Auto runs. While Android Auto runs, it is null: then the music card shows, or the card of a
 * call, and "All apps" works. [onSettings] is null while Android Auto's own bar shows: then there is no Settings card.
 *
 * The strip at the left is for the bar ([CarBar]), which is a part of its own. A card whose step is not built yet does not show.
 */
@Composable
internal fun HomePage(
    guide: CarScreen?, keys: MusicKeys, calls: CarCalls, onOpenAa: () -> Unit, onAllApps: () -> Unit, onSettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val units = CarUi.units
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val home = remember(units, rtl) { HomeLayout(units, rtl) }
    Box(modifier.fillMaxSize().background(CarUi.colors.ground), contentAlignment = AbsoluteAlignment.TopLeft) {
        if (guide == null) {
            CallOrMusicCard(calls, keys, Modifier.at(home.music))
        } else {
            StartGuide(guide, onOpenAa, Modifier.at(home.music))
            Box(Modifier.at(home.drive).card(), contentAlignment = Alignment.Center) {
                MusicButtons(
                    keys, R.drawable.ic_play_pause,
                    play = units.pick(156, 120), playIconSize = units.pick(112, 86), side = units.pick(124, 100), gap = units.pick(52, 20),
                )
            }
        }
        ClockCard(Modifier.at(home.clock))
        SmallCard(R.drawable.ic_apps, stringResource(R.string.car_all_apps), "car.all_apps", on = guide == null, onAllApps, Modifier.at(home.allApps))
        if (onSettings != null) {
            SmallCard(R.drawable.ic_tune, stringResource(R.string.settings), "car.settings", on = true, onSettings, Modifier.at(home.settings))
        }
    }
}

internal fun Modifier.at(place: Place) = absoluteOffset(place.x.dp, place.y.dp).size(place.width.dp, place.height.dp)

@Composable
internal fun Modifier.card() = clip(RoundedCornerShape(CARD_CORNER.dp)).background(CarUi.colors.card)

/**
 * The clock fills only the first part of its card. The rest is for the next prayer and for the phone's widget. The prayer
 * stands under the widget's box, and beside the clock while no box shows.
 */
@Composable
private fun ClockCard(modifier: Modifier) {
    val units = CarUi.units
    val face = rememberClockFace(rememberCarClock(units.pick("EEEEdMMMM", "EEEdMMM")))
    val now = face.clock
    FollowDayAndNight(now.time)
    Box(modifier.card()) {
        Column(
            Modifier.width(units.pick(440, 290).dp).fillMaxHeight().padding(horizontal = units.pick(20, 12).dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val size = units.pick(150f, 100f)
            CarText(now.time, CarType.digits(size), CarUi.colors.text, Modifier.digitsLine(size))
            Spacer(Modifier.height(units.pick(16, 12).dp))
            CarText(now.date, CarType.text(units.pick(34f, 28f)), CarUi.colors.text2)
        }
        val widget = face.widget
        // One dp of this display in units: the widget's app counts in dp.
        val unitsPerDp = LocalContext.current.resources.displayMetrics.density / units.scale
        val box = widget?.let { WidgetBox.of(units, it.shape, unitsPerDp) }
        var widgetShows by remember(widget?.id) { mutableStateOf(false) }
        if (widget != null && box != null) {
            WidgetInBox(widget, box, unitsPerDp, widgetShows, { widgetShows = it }, Modifier.align(Alignment.TopEnd).padding(top = WIDGET_EDGE.dp, end = WIDGET_EDGE.dp))
        }
        if (box != null && widgetShows) {
            // In the drawings, the prayer starts a little after the box's own start.
            val width = box.width - units.pick(16, 4)
            NextPrayerLine(
                face.prayer, PrayerSizes.underBox(units, box.flat),
                Modifier.align(Alignment.TopEnd).padding(top = (WIDGET_EDGE + box.height).dp, end = WIDGET_EDGE.dp).width(width.dp).fillMaxHeight(),
            )
        } else {
            NextPrayerLine(
                face.prayer, PrayerSizes.besideClock(units),
                Modifier.fillMaxSize().padding(start = units.pick(460, 298).dp, end = units.pick(32, 20).dp),
            )
        }
    }
}

/** The widget's box stands this far from the top and from the outer edge of the clock card. */
private const val WIDGET_EDGE = 20

/** The time and the date, new with each minute and when the phone's clock or time zone changes. [dateParts] is a pattern skeleton. */
@Composable
internal fun rememberCarClock(dateParts: String): CarClock {
    val context = LocalContext.current
    val phone = LocalConfiguration.current.locales[0]
    var clock by remember(dateParts, phone) { mutableStateOf(clockNow(context, phone, dateParts)) }
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        // A new time, a new time zone, or a change between 12 and 24 hours.
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                changes++
            }
        }
        val filter = IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_TIMEZONE_CHANGED) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    LaunchedEffect(changes, dateParts, phone) {
        while (true) {
            // Before the text: when the minute changes in between, the next run comes at once and not a minute later.
            val wait = CarClock.msToNextMinute(System.currentTimeMillis())
            clock = clockNow(context, phone, dateParts)
            delay(wait)
        }
    }
    return clock
}

private fun clockNow(context: Context, phone: Locale, dateParts: String): CarClock {
    val locale = CarClock.dateLocale(phone)
    return CarClock.of(LocalDateTime.now(), DateFormat.is24HourFormat(context), locale, DateFormat.getBestDateTimePattern(locale, dateParts))
}

/** A small card that is one button: All apps or Settings. With [on] = false, it looks off and does nothing. [log] names the tap. */
@Composable
private fun SmallCard(@DrawableRes icon: Int, name: String, log: String, on: Boolean, onTap: () -> Unit, modifier: Modifier) {
    val colors = CarUi.colors
    val color = if (on) colors.text else colors.off
    val touches = remember { MutableInteractionSource() }
    Column(
        modifier
            .clip(RoundedCornerShape(CARD_CORNER.dp))
            .background(pressedColor(colors.card, colors.text, touches))
            .clickable(touches, indication = null, enabled = on, role = Role.Button) {
                ActivityLog.tap(log)
                onTap()
            }
            .padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(icon), contentDescription = null, Modifier.size(50.dp), colorFilter = ColorFilter.tint(color))
        Spacer(Modifier.height(6.dp))
        CarText(name, CarType.label(28f), color, align = TextAlign.Center)
    }
}
