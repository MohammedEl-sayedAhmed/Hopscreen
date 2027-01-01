package io.github.mohammedelsayedahmed.hopscreen.ui

import android.app.Activity
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeWidget
import io.github.mohammedelsayedahmed.hopscreen.carui.WeatherWidgets
import io.github.mohammedelsayedahmed.hopscreen.carui.WidgetState
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The row "Weather" on the page of the car's Home (#262): the chosen widget or "None". When the car cannot show the
 * chosen widget, one sentence under the row says why. The car itself never shows an error text.
 */
@Composable
internal fun WeatherRow(onOpen: () -> Unit) {
    val context = LocalContext.current
    val tick = settingsTick().intValue
    val (state, name) = remember(tick) {
        val state = HomeWidget.state(context)
        state to HomeWidget.hosted(context)?.takeIf { state.named }?.let { HomeWidget.offer(context, it.info).title }
    }
    DashGroup {
        ChevronRow(stringResource(R.string.car_home_widget), name ?: stringResource(R.string.car_widget_none), "car_home.widget", onOpen)
    }
    state.sentence?.let {
        Text(
            stringResource(it), color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 10.dp),
        )
    }
}

/**
 * The widgets that the driver can choose for the car's Home (#262): "None", the widgets of weather apps, and behind
 * "Other widgets" all the rest, because nobody knows every weather app. After a choice, Android asks once if Hopscreen
 * may show widgets, and a widget with a setup page of its own opens it.
 *
 * A tap has the same name in the activity log for every widget. The chosen one stands in the settings part of the log.
 */
@Composable
fun CarWidgetScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val tick = settingsTick().intValue
    val state = remember(tick) { HomeWidget.state(context) }
    val chosen = remember(tick) { AppSettings.string(context, HomeWidget.KEY).takeIf { state.named } }
    // The names and the pictures come out of other apps, which takes a while.
    val lists by produceState<Pair<List<HomeWidget.Choice>, List<HomeWidget.Choice>>?>(null) {
        value = withContext(Dispatchers.Default) {
            val offers = HomeWidget.offers(context)
            val sorted = WeatherWidgets.sort(offers.map { it.offer }, context.packageName)
            val byKey = offers.associateBy { it.offer.key }
            sorted.weather.mapNotNull { byKey[it.key] } to sorted.others.mapNotNull { byKey[it.key] }
        }
    }
    var othersOpen by rememberSaveable { mutableStateOf(false) }

    /** The widget is bound. Its own setup page comes now, if it has one. */
    fun take(id: Int, provider: ComponentName) {
        (context as? Activity)?.let { HomeWidget.take(it, id, provider) } ?: HomeWidget.drop(context, id)
    }

    // The widget that waits for the driver's answer. Saved, because Android can make this page again meanwhile.
    var askedId by rememberSaveable { mutableIntStateOf(NOTHING_ASKED) }
    var askedProvider by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { if (askedId == NOTHING_ASKED) HomeWidget.dropLeftOvers(context) }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        val id = askedId
        askedId = NOTHING_ASKED
        if (id == NOTHING_ASKED) return@rememberLauncherForActivityResult
        val provider = ComponentName.unflattenFromString(askedProvider)
        if (answer.resultCode == Activity.RESULT_OK && provider != null) take(id, provider) else HomeWidget.drop(context, id)
    }

    fun choose(choice: HomeWidget.Choice?) {
        // A second fast tap, before Android's question covers this page.
        if (askedId != NOTHING_ASKED) return
        if (choice == null) return HomeWidget.forget(context)
        if (choice.offer.key == chosen) return
        val id = HomeWidget.newId(context) ?: return
        val provider = choice.info.provider
        if (HomeWidget.bind(context, id, provider)) return take(id, provider)
        askedId = id
        askedProvider = provider.flattenToString()
        runCatching { question.launch(HomeWidget.question(id, provider)) }.onFailure {
            askedId = NOTHING_ASKED
            HomeWidget.drop(context, id)
        }
    }

    SubScreen(stringResource(R.string.car_home_widget), "car_widget", onBack) {
        Text(
            stringResource(R.string.car_widget_body), color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        val (weather, others) = lists ?: return@SubScreen
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
            val none = ChoiceItem("none", stringResource(R.string.car_widget_none))
            val at = weather.indexOfFirst { it.offer.key == chosen }
            // A widget that is gone leaves no row selected: "None" is then a choice that the driver can still make.
            val selected = when {
                state == WidgetState.NONE -> 0
                at >= 0 -> at + 1
                else -> NO_ROW
            }
            ChoiceCard(listOf(none) + weather.map { it.item() }, selected, "car_widget") { choose(weather.getOrNull(it - 1)) }
        }
        if (weather.isEmpty()) {
            Text(
                stringResource(R.string.car_widget_no_weather), color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 36.dp),
            )
        }
        // Open from the start when the chosen widget is one of them, so that the driver sees the choice.
        if (othersOpen || others.any { it.offer.key == chosen }) {
            GroupLabel(stringResource(R.string.car_widget_others))
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                ChoiceCard(others.map { it.item() }, others.indexOfFirst { it.offer.key == chosen }, "car_widget") { choose(others[it]) }
            }
        } else if (others.isNotEmpty()) {
            Box(Modifier.padding(top = 12.dp)) {
                DashGroup { ChevronRow(stringResource(R.string.car_widget_others), null, "car_widget.others") { othersOpen = true } }
            }
        }
    }
}

/** One row: the app, the widget when its name says more, and the picture that the widget's maker gave it. */
private fun HomeWidget.Choice.item() =
    ChoiceItem("choice", offer.app, offer.widget.takeIf { offer.title != offer.app }) { WidgetPicture(info) }

@Composable
private fun WidgetPicture(info: AppWidgetProviderInfo) {
    val context = LocalContext.current
    val (width, height) = with(LocalDensity.current) { 72.dp.roundToPx() to 48.dp.roundToPx() }
    val picture by produceState<ImageBitmap?>(null, info.provider) {
        value = withContext(Dispatchers.Default) { runCatching { smallPicture(context, info, width, height) }.getOrNull() }
    }
    Box(Modifier.size(72.dp, 48.dp), contentAlignment = Alignment.Center) {
        picture?.let { Image(it, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
    }
}

/** The maker's preview picture, or the icon, made small at once: a long list of full pictures would fill the memory. */
private fun smallPicture(context: Context, info: AppWidgetProviderInfo, width: Int, height: Int): ImageBitmap? {
    val drawable = info.loadPreviewImage(context, 0) ?: info.loadIcon(context, 0) ?: return null
    val ownWidth = drawable.intrinsicWidth.takeIf { it > 0 } ?: width
    val ownHeight = drawable.intrinsicHeight.takeIf { it > 0 } ?: height
    val scale = minOf(width.toFloat() / ownWidth, height.toFloat() / ownHeight)
    return drawable.toBitmap((ownWidth * scale).toInt().coerceAtLeast(1), (ownHeight * scale).toInt().coerceAtLeast(1)).asImageBitmap()
}

private const val NOTHING_ASKED = -1
private const val NO_ROW = -1
