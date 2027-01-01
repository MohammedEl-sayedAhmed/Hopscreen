package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.accessibilityservice.AccessibilityServiceInfo
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.toArgb
import io.github.mohammedelsayedahmed.hopscreen.MainActivity
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.carui.BarButton
import io.github.mohammedelsayedahmed.hopscreen.carui.CarColors
import io.github.mohammedelsayedahmed.hopscreen.carui.GeoPlace
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeWidget
import io.github.mohammedelsayedahmed.hopscreen.carui.PrayerPlace
import io.github.mohammedelsayedahmed.hopscreen.carui.WeatherWidgets
import io.github.mohammedelsayedahmed.hopscreen.carui.WidgetBox
import io.github.mohammedelsayedahmed.hopscreen.carui.WidgetOffer
import io.github.mohammedelsayedahmed.hopscreen.carui.WidgetState
import io.github.mohammedelsayedahmed.hopscreen.carui.WidgetView
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.CarHomeScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.CarWidgetScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.HopscreenTheme
import io.github.mohammedelsayedahmed.hopscreen.video.CarDisplay
import kotlin.math.roundToInt

/**
 * The phone's widget on Home (#262): the box in each look, what the car shows when a widget does not work, that no tap
 * reaches the widget, that nothing of its drawing gets into a log, and the page on the phone with Android's own question.
 *
 * The widgets are made up and live in the check program (MadeUpWeatherWidget.java), which Android sees as another app.
 */
internal val widgetChecks = Section("widget") {
    val start = SystemClock.uptimeMillis()
    prepare()
    lists()
    firstDrawing()
    greyPicture()
    changedWidget()
    boxPictures()
    neverStretched()
    quietWidget()
    goneWidget()
    nothingInALog()
    phonePage()
    forget()
    PrayerPlace.shared.forget()
    say("INFO the section took ${(SystemClock.uptimeMillis() - start) / 1000} s")
}

private val WEATHER = MadeUpWeatherWidget::class.java
private val FLAT = MadeUpFlatWidget::class.java
private val SMALL = MadeUpSmallWidget::class.java
private val QUIET = MadeUpQuietWidget::class.java
private val SETUP = MadeUpSetupWidget::class.java

/** The check program, as Android names it. */
private val Bench.testApp: String get() = program.context.packageName

private fun Bench.prepare() {
    // The bench removes these after the section, also after an error.
    for (key in listOf(HomeWidget.KEY, HomeWidget.KEY_ID, HomeWidget.KEY_SILENT, HomeWidget.KEY_SETUP_ID)) setting(key, null)
    setting(AppSettings.KEY_CAR_HOME_PRAYER, true)
    // A made-up place, so that the prayer stands under the box. The phone has no location here, and the app keeps this one.
    PrayerPlace.shared.read(on = { true }) { GeoPlace(10.0, 1.0) }
    // Android's own question comes once, on the phone page. The checks of the car answer it here.
    phone.shell("appwidget grantbind --package ${app.packageName} --user 0")
}

/** Sends a look to a made-up widget. A message from the shell also reaches an app that Android keeps stopped. */
private fun Bench.draw(widget: Class<*>, look: String) {
    phone.shell(
        "am broadcast --include-stopped-packages -n $testApp/${widget.name} -a ${MadeUpWeatherWidget.DRAW} --es ${MadeUpWeatherWidget.LOOK} $look",
    )
}

/** Makes [widget] the widget of Home, as the phone page does after Android's question. Gives its number. */
private fun Bench.choose(widget: Class<*>): Int {
    val provider = ComponentName(testApp, widget.name)
    var id: Int? = null
    program.runOnMainSync {
        val new = HomeWidget.newId(app) ?: return@runOnMainSync
        if (HomeWidget.bind(app, new, provider)) {
            HomeWidget.choose(app, new, provider)
            id = new
        } else {
            HomeWidget.drop(app, new)
        }
    }
    return checkNotNull(id) { "Android did not give ${widget.simpleName} to the app" }
}

/** The numbers of all widgets that Android keeps for the app. */
private fun Bench.numbers(): List<Int> {
    var all = emptyList<Int>()
    program.runOnMainSync { all = AppWidgetHost(app, HomeWidget.HOST_ID).appWidgetIds.toList() }
    return all
}

private fun Bench.forget() = program.runOnMainSync { HomeWidget.forget(app) }

/** The size that the widget's app heard, in dp. */
private fun Bench.toldSize(): Pair<Int, Int>? {
    val id = HomeWidget.hosted(app)?.id ?: return null
    val options = AppWidgetManager.getInstance(app).getAppWidgetOptions(id)
    return options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) to options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
}

/** Where the box of the chosen widget stands on a car screen, in units, and the colours of some of its points. */
private class BoxOnCar(private val rig: CarRig, val box: WidgetBox, val dp: Pair<Int, Int>) {
    private val clock = rig.home.clock
    private val rtl = rig.window!!.layer.layoutDirection == View.LAYOUT_DIRECTION_RTL
    private val x = if (rtl) clock.x + EDGE else clock.right - EDGE - box.width
    private val y = clock.y + EDGE
    private val widgetX = x + (box.width - box.widgetWidth) / 2
    private val widgetY = y + (box.height - box.widgetHeight) / 2
    val middleX = x + box.width / 2
    val middleY = y + box.height / 2

    /** The ground of the made-up widget, above its text and beside its mark. With no box, the card shows here. */
    fun ground() = rig.colourAt(widgetX + box.widgetWidth * 0.75f, widgetY + 3)

    /** The small bar at the top of the made-up widget. */
    fun mark() = rig.colourAt(widgetX + box.widgetWidth / 2, widgetY + 3)

    /** In the box, beside a widget that is smaller than its box. */
    fun beside() = rig.colourAt(x + 8, middleY)

    private companion object {
        const val EDGE = 20
    }
}

private fun Bench.boxOn(rig: CarRig): BoxOnCar {
    val hosted = checkNotNull(HomeWidget.hosted(app)) { "no widget is chosen" }
    // The app reads this from the window. The checks count it from the size of the screen.
    val unitsPerDp = CarDisplay.densityDpi(rig.car.width, rig.car.height) / 160f / rig.units.scale
    val box = WidgetBox.of(rig.units, hosted.shape, unitsPerDp)
    return BoxOnCar(rig, box, box.widgetDp(unitsPerDp))
}

/** The colour below the dark layer that the night puts over a widget. */
private fun dimmed(colour: Int, night: Boolean): Int {
    if (!night) return colour
    fun part(value: Int) = (value * 0.7f).roundToInt()
    return Color.rgb(part(Color.red(colour)), part(Color.green(colour)), part(Color.blue(colour)))
}

private fun card(night: Boolean) = CarColors.of(night).card.toArgb()

/** A car screen with Home open over a still Android Auto, at the start of a minute. */
private fun Bench.homeOn(width: Int, height: Int, night: Boolean): BarRig {
    val screen = BarRig(this, width, height)
    nightLook(night)
    phone.setClock()
    screen.startVideo()
    screen.openHome()
    return screen
}

private fun Bench.lists() {
    val offers = HomeWidget.offers(app).map { it.offer }
    val lists = WeatherWidgets.sort(offers, app.packageName)
    fun ours(list: List<WidgetOffer>) = list.filter { it.packageName == testApp }.map { it.widget }
    check(
        "a word in one of its names puts a widget into the list of weather widgets",
        ours(lists.weather) == listOf("Made-up Forecast", "Made-up Weather", "Made-up Weather, setup", "Made-up Weather, small"), ours(lists.weather),
    )
    check("a widget without such a word is among the other widgets", ours(lists.others) == listOf("Made-up Clock"), ours(lists.others))
    say("INFO this Android offers ${offers.size} widgets, and the app takes ${lists.weather.size} of them for weather widgets")
}

/** One car screen with the light widget: its first drawing, its size, a tap, a new drawing behind Android Auto, a broken drawing. */
private fun Bench.firstDrawing() {
    val user = phone.shell("dumpsys package $testApp").lineSequence().firstOrNull { it.trim().startsWith("User 0:") }.orEmpty()
    val stopped = "stopped=true" in user
    choose(WEATHER)
    val screen = homeOn(1760, 720, night = false)
    val rig = screen.rig
    val place = boxOn(rig)
    // Nobody asked the widget for a drawing yet: Android starts its app when Hopscreen gets the widget.
    val drew = waitUntil(20_000) { near(place.ground(), MadeUpWeatherWidget.LIGHT) }
    if (stopped) {
        pictures.save("widget-app-never-opened", rig.car.still())
        check("the widget of an app that was never opened draws as soon as it is chosen", drew != null, "after $drew ms, %08x".format(place.ground()))
    } else {
        say("INFO Android did not keep the made-up app stopped, so the widget of an app that was never opened is not checked")
    }
    pictures.save("widget-en-day-high", rig.car.still())
    check("the box shows what the widget's app draws", drew != null, "after $drew ms")
    check("by day, the widget gets the colours of the day", near(place.mark(), MadeUpWeatherWidget.MARK_DAY), "%08x".format(place.mark()))
    check("its app hears the size of its place: 312 x 156 dp on this screen", toldSize() == place.dp && place.dp == (312 to 156), "${toldSize()}")

    rig.touches.clear()
    rig.tapUnits(place.middleX, place.middleY)
    SystemClock.sleep(1500)
    check("a tap on the box changes nothing", near(place.ground(), MadeUpWeatherWidget.LIGHT) && rig.homeShows() && rig.touches.isEmpty(), rig.touches)
    // The same click inside the view turns the made-up widget red. So the tap before did not get that far.
    rig.onMain { (find(rig.window!!.layer) { it is WidgetView } as? ViewGroup)?.getChildAt(0)?.performClick() }
    val clicked = waitUntil(10_000) { near(place.ground(), MadeUpWeatherWidget.CLICKED) }
    check("the made-up widget does answer a click that reaches it", clicked != null)
    draw(WEATHER, MadeUpWeatherWidget.SUN)
    waitUntil(10_000) { near(place.ground(), MadeUpWeatherWidget.LIGHT) }

    screen.tap(BarButton.MAPS)
    checkNotNull(waitUntil(5000) { !rig.door.open && !rig.homeShows() }) { "Android Auto did not come back" }
    // Back to the start of the minute: the clock of the bar must not give a picture of its own meanwhile.
    phone.setClock()
    rig.car.still()
    val before = rig.car.pictures
    draw(WEATHER, MadeUpWeatherWidget.RAIN)
    SystemClock.sleep(2500)
    check(
        "a new drawing of the widget gives the car no picture while Android Auto is in front, and the video keeps its surface",
        rig.car.pictures == before && screen.surfaces == 1 && screen.lostSurfaces == 0, "${rig.car.pictures - before} pictures",
    )
    screen.openHome()
    val fresh = waitUntil(10_000) { near(place.ground(), MadeUpWeatherWidget.LIGHT_RAIN) }
    check("Home has the new drawing when it opens again", fresh != null, "after $fresh ms")

    draw(WEATHER, MadeUpWeatherWidget.BROKEN)
    val hidden = waitUntil(10_000) { near(place.ground(), card(false)) }
    pictures.save("widget-broken-drawing", rig.car.still())
    check("a drawing that Android cannot build shows no box and no error text", hidden != null)
    draw(WEATHER, MadeUpWeatherWidget.SUN)
    check("the next good drawing shows again", waitUntil(10_000) { near(place.ground(), MadeUpWeatherWidget.LIGHT) } != null)
    rig.end()
}

/**
 * Android's own grey picture in the place of a widget. Android shows the same one for an app that is stopped and for one
 * that is paused. The checks pause the app: a stop would also end the check program, which is a part of it.
 */
private fun Bench.greyPicture() {
    choose(WEATHER)
    val screen = homeOn(1760, 720, night = false)
    val place = boxOn(screen.rig)
    checkNotNull(waitUntil(15_000) { near(place.ground(), MadeUpWeatherWidget.LIGHT) }) { "the widget does not show" }
    try {
        val answer = phone.shell("pm suspend --user 0 $testApp").trim()
        val hidden = waitUntil(15_000) { near(place.ground(), card(false)) }
        pictures.save("widget-app-paused", screen.rig.car.still())
        check("Android's grey picture for a paused app shows no box", hidden != null && near(place.ground(), card(false)), "%08x, $answer".format(place.ground()))
        // Without this, a box that is away for another reason would pass.
        var content: String? = null
        screen.rig.onMain { content = (find(screen.rig.window!!.layer) { it is WidgetView } as? ViewGroup)?.getChildAt(0)?.let(::firstIdOf) }
        check("Android did put a picture of its own there", content?.startsWith("android:") == true, "$content")
    } finally {
        phone.shell("pm unsuspend --user 0 $testApp")
    }
    check("the widget shows again after the pause", waitUntil(15_000) { near(place.ground(), MadeUpWeatherWidget.LIGHT) } != null)
    screen.rig.end()
}

/** The driver tries one widget and then another one, and Home is open all the time. */
private fun Bench.changedWidget() {
    choose(WEATHER)
    val screen = homeOn(1760, 720, night = false)
    val rig = screen.rig
    val first = boxOn(rig)
    checkNotNull(waitUntil(15_000) { near(first.ground(), MadeUpWeatherWidget.LIGHT) }) { "the widget does not show" }
    choose(FLAT)
    val second = boxOn(rig)
    phone.setClock(Phone.FULL_MINUTE + 55_000)
    val came = waitUntil(40_000) { near(second.ground(), MadeUpWeatherWidget.DARK) }
    check("another widget takes the place of the first one with the next minute", came != null, "after $came ms")
    draw(FLAT, MadeUpWeatherWidget.RAIN)
    val fresh = waitUntil(10_000) { near(second.ground(), MadeUpWeatherWidget.DARK_RAIN) }
    pictures.save("widget-changed-while-open", rig.car.still())
    check("the other widget keeps itself up to date", fresh != null, "after $fresh ms, %08x".format(second.ground()))
    // The next pictures want the first drawing. No check here: this is the same way as above.
    draw(FLAT, MadeUpWeatherWidget.SUN)
    waitUntil(10_000) { near(second.ground(), MadeUpWeatherWidget.DARK) }
    rig.end()
}

/** The name of the first id in a widget's drawing, with the app that it comes from. */
private fun firstIdOf(drawing: View): String? {
    val view = find(drawing) { it.id != View.NO_ID } ?: return null
    return runCatching { view.resources.getResourceName(view.id) }.getOrNull()
}

/** The picture of one look, and what a picture cannot say to a program: the layer of the night, the night of the widget, its size. */
private fun Bench.boxPicture(look: Look, name: String, ground: Int) {
    // With another widget, each look would wait to its end. So a wrong choice ends the section at once.
    val widget = if (name == "flat") FLAT else WEATHER
    val chosen = AppSettings.string(app, HomeWidget.KEY)
    if (!chosen.endsWith(".${widget.simpleName}")) error("$look, $name: the chosen widget is $chosen")
    val screen = homeOn(look.width, look.height, look.night)
    val rig = screen.rig
    val place = boxOn(rig)
    val shows = waitUntil(15_000) { near(place.ground(), dimmed(ground, look.night)) }
    pictures.save("widget-${look.name}-$name", rig.car.still())
    val mark = if (look.night) MadeUpWeatherWidget.MARK_NIGHT else MadeUpWeatherWidget.MARK_DAY
    check(
        "$look, $name: the widget shows, with the dark layer and its own night colours only by night",
        shows != null && near(place.mark(), dimmed(mark, look.night)), "ground %08x, mark %08x".format(place.ground(), place.mark()),
    )
    check("$look, $name: its app hears ${place.dp.first} x ${place.dp.second} dp", toldSize() == place.dp, "${toldSize()}")
    rig.end()
}

/** The high box in every look that the ticket names, and the flat one in some of them. */
private fun Bench.boxPictures() {
    choose(WEATHER)
    // The first one is the picture of firstDrawing().
    for ((width, height) in SCREENS.drop(1)) boxPicture(Look(width, height, ENGLISH, night = false), "high", MadeUpWeatherWidget.LIGHT)
    for ((width, height) in SCREENS) boxPicture(Look(width, height, ENGLISH, night = true), "high", MadeUpWeatherWidget.LIGHT)
    phone.setLanguage(ARABIC)
    for (night in listOf(false, true)) for ((width, height) in SCREENS) {
        boxPicture(Look(width, height, ARABIC, night), "high", MadeUpWeatherWidget.LIGHT)
    }
    choose(FLAT)
    boxPicture(Look(1760, 720, ARABIC, night = false), "flat", MadeUpWeatherWidget.DARK)
    phone.setLanguage(ENGLISH)
    for ((width, height) in listOf(1760 to 720, 1024 to 600, 800 to 480)) boxPicture(Look(width, height, ENGLISH, night = false), "flat", MadeUpWeatherWidget.DARK)
    boxPicture(Look(1760, 720, ENGLISH, night = true), "flat", MadeUpWeatherWidget.DARK)
}

/** By night, so that the picture also shows where the dark layer ends. */
private fun Bench.neverStretched() {
    choose(SMALL)
    val screen = homeOn(1760, 720, night = true)
    val place = boxOn(screen.rig)
    val shows = waitUntil(15_000) { near(place.ground(), dimmed(MadeUpWeatherWidget.LIGHT, night = true)) }
    pictures.save("widget-smaller-than-its-box", screen.rig.car.still())
    check(
        "a widget that names a largest size is not stretched, and the card shows around it",
        shows != null && place.box.widgetWidth < place.box.width && near(place.beside(), card(true)), "beside it %08x".format(place.beside()),
    )
    check("its app hears its own largest size, 190 x 95 dp", toldSize() == (190 to 95), "${toldSize()}")
    screen.rig.end()
}

/** A widget that never draws, and Home without a widget: both must be the Home from before this step. */
private fun Bench.quietWidget() {
    choose(QUIET)
    var screen = homeOn(1760, 720, night = false)
    val place = boxOn(screen.rig)
    SystemClock.sleep(2000)
    val quiet = screen.rig.car.still()
    check("a widget that draws nothing shows no box and no waiting picture", near(place.ground(), card(false)), "%08x".format(place.ground()))
    val silent = waitUntil(25_000) { HomeWidget.state(app) == WidgetState.SILENT }
    check("after some seconds, the phone knows that this widget shows nothing", silent != null, "after $silent ms more")
    screen.rig.end()

    forget()
    screen = homeOn(1760, 720, night = false)
    val none = screen.rig.car.still()
    pictures.save("widget-none", none)
    val different = differentPixels(quiet, none)
    if (different != 0) pictures.save("widget-draws-nothing", quiet)
    check("Home with such a widget is the same picture as Home without a widget", different == 0, "$different pixels differ")
    screen.rig.end()
}

/**
 * Android no longer has the widget for the app, as after its app was removed. The checks cannot remove an app, so they
 * delete the widget on Android's side, behind the back of the app.
 */
private fun Bench.goneWidget() {
    val id = choose(WEATHER)
    val screen = homeOn(1760, 720, night = false)
    val rig = screen.rig
    val place = boxOn(rig)
    checkNotNull(waitUntil(15_000) { near(place.ground(), MadeUpWeatherWidget.LIGHT) }) { "the widget does not show" }
    rig.onMain { AppWidgetHost(app, HomeWidget.HOST_ID).deleteAppWidgetId(id) }
    check("the phone knows that the widget is gone", HomeWidget.state(app) == WidgetState.GONE, HomeWidget.state(app))
    phone.setClock(Phone.FULL_MINUTE + 55_000)
    val away = waitUntil(40_000) { near(place.ground(), card(false)) }
    pictures.save("widget-gone", rig.car.still())
    check("the box goes away with the next minute", away != null, "after $away ms")
    rig.end()
    forget()
}

private fun Bench.nothingInALog() {
    val secrets = listOf(Secret("the first town", MadeUpWeatherWidget.TOWN), Secret("the second town", MadeUpWeatherWidget.OTHER_TOWN))
    // The name of the chosen widget is not private: the settings part of the app's log has it.
    staysPrivate("what the widget shows", secrets, written = WEATHER.simpleName)
}

/** A page of the phone app in front, with the content that a check gives it. */
private class PhonePage(private val bench: Bench) {
    private val automation = bench.program.uiAutomation
    private var page: ComponentActivity? = null
    private var shown = 0

    fun open() {
        bench.phone.shell("svc power stayon true")
        bench.phone.shell("input keyevent KEYCODE_WAKEUP")
        bench.phone.shell("wm dismiss-keyguard")
        // For the button of Android's question, which has no text that is the same on every Android.
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS }
        page = bench.program.startActivitySync(Intent(bench.app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
    }

    /** A new number makes a new page each time: an open page reads the state of the widget only after a change of a setting. */
    fun show(content: @Composable () -> Unit) {
        val number = ++shown
        bench.program.runOnMainSync { page!!.setContent { HopscreenTheme { key(number) { content() } } } }
        settle()
    }

    fun settle() {
        bench.program.waitForIdleSync()
        SystemClock.sleep(800)
    }

    fun picture(name: String) {
        settle()
        automation.takeScreenshot()?.let { bench.pictures.save(name, it.copy(Bitmap.Config.ARGB_8888, false)) }
    }

    private fun all(node: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
        yield(node)
        for (i in 0 until node.childCount) node.getChild(i)?.let { yieldAll(all(it)) }
    }

    /**
     * Every text of the window in front, with the name of its app first. Android keeps an earlier answer for a while,
     * and that can be the page from before, so each read asks the page itself.
     */
    fun texts(): List<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) automation.clearCache()
        val root = automation.rootInActiveWindow ?: return listOf("no window")
        return listOf("${root.packageName}") + all(root).mapNotNull { it.text?.toString()?.takeIf(String::isNotBlank) }.toList()
    }

    fun has(text: String) = has(text, texts())
    private fun has(text: String, texts: List<String>) = texts.drop(1).any { text in it }

    /** One PASS or FAIL line about the page: it has each of [there] and none of [notThere]. The line has the same texts that decide. */
    fun checkTexts(name: String, there: List<String>, notThere: List<String> = emptyList()) {
        var seen = emptyList<String>()
        fun right() = there.all { has(it, seen) } && notThere.none { has(it, seen) }
        waitUntil(10_000) {
            seen = texts()
            right()
        }
        bench.check(name, right(), seen)
    }

    /** Clicks the row or the button with [text]. */
    fun click(text: String): Boolean {
        val root = automation.rootInActiveWindow ?: return false
        var node = all(root).firstOrNull { text in it.text?.toString().orEmpty() }
        while (node != null && !node.isClickable) node = node.parent
        return node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    /** The buttons of Android's own question, when that question is in front. */
    fun yesButton() = questionButton("android:id/button1")
    fun noButton() = questionButton("android:id/button2")

    private fun questionButton(id: String): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) automation.clearCache()
        val root = automation.rootInActiveWindow ?: return null
        if (root.packageName?.toString() == bench.app.packageName) return null
        return root.findAccessibilityNodeInfosByViewId(id).firstOrNull()
    }

    fun close() {
        val old = page ?: return
        page = null
        bench.program.runOnMainSync { old.finish() }
        waitUntil(10_000) { old.isDestroyed }
        SystemClock.sleep(500)
    }
}

/** With the flat widget chosen: each way in which a new choice ends without a new widget, and a setup page that ends well. */
private fun Bench.otherAnswers(page: PhonePage) {
    val old = checkNotNull(HomeWidget.hosted(app)) { "no widget is chosen" }.id
    fun stays() = HomeWidget.hosted(app)?.id == old && AppSettings.string(app, HomeWidget.KEY).endsWith(FLAT.simpleName) && numbers() == listOf(old)
    fun openList() {
        page.show { CarWidgetScreen(onBack = {}) }
        checkNotNull(waitUntil(20_000) { page.has("Made-up Weather, small") }) { "the list does not show" }
    }

    openList()
    page.click("Made-up Weather, small")
    val asked = waitUntil(15_000) { page.noButton() != null }
    val two = numbers().size == 2
    page.noButton()?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    val back = waitUntil(15_000) { page.has("Made-up Weather, small") && stays() }
    check("after the driver's no, the old widget stays and the new number is gone", asked != null && two && back != null, "${numbers()}, old $old")
    phone.shell("appwidget grantbind --package ${app.packageName} --user 0")

    page.click("Made-up Weather, setup")
    val opened = waitUntil(15_000) { page.has(MadeUpSetupPage.LEAVE) }
    page.picture("phone-setup-page")
    check("a widget with a setup page opens it, and the old widget stays meanwhile", opened != null && HomeWidget.hosted(app)?.id == old, page.texts())
    page.click(MadeUpSetupPage.LEAVE)
    val left = waitUntil(15_000) { page.has("Made-up Weather, setup") && stays() }
    check("a setup page that the driver leaves changes nothing", left != null, "${numbers()}, old $old")

    // As after a page that ended during Android's question.
    program.runOnMainSync { HomeWidget.newId(app) }
    val stray = numbers().size == 2
    openList()
    check("the page deletes a number that no choice uses", stray && waitUntil(10_000) { stays() } != null, "${numbers()}, old $old")

    page.click("Made-up Weather, setup")
    waitUntil(15_000) { page.has(MadeUpSetupPage.FINISH) }
    page.click(MadeUpSetupPage.FINISH)
    val taken = waitUntil(15_000) { AppSettings.string(app, HomeWidget.KEY).endsWith(SETUP.simpleName) && HomeWidget.state(app) == WidgetState.CHOSEN }
    check("after the setup, the new widget is the widget of Home, and the old one is gone", taken != null && old !in numbers() && numbers().size == 1, "${numbers()}, old $old")
    choose(FLAT)
}

/** What the phone page says about a widget that the car cannot show. */
private fun Bench.sentences() = listOf(R.string.car_widget_gone, R.string.car_widget_silent).map(app::getString)

/** The row "Weather" and its list on the phone: each state of the row, a real choice with Android's question, and the pictures. */
private fun Bench.phonePage() {
    val page = PhonePage(this)
    try {
        // From here on, Android asks its question again.
        phone.shell("appwidget revokebind --package ${app.packageName} --user 0")
        page.open()
        page.show { CarHomeScreen(onBack = {}, onWidget = {}) }
        page.picture("phone-none")
        page.checkTexts("without a choice, the row says None and no sentence", listOf(app.getString(R.string.car_widget_none)), sentences())

        page.show { CarWidgetScreen(onBack = {}) }
        waitUntil(20_000) { page.has("Made-up Forecast") }
        page.picture("phone-list")
        page.checkTexts(
            "the list has the weather widgets, and the others wait behind their own row",
            listOf("Made-up Forecast", "Made-up Weather", app.getString(R.string.car_widget_others)), listOf("Made-up Clock"),
        )
        val tapped = page.click("Made-up Forecast")
        val asked = waitUntil(15_000) { page.yesButton() != null }
        page.picture("phone-android-asks")
        check("after the choice of a widget, Android asks its own question", tapped && asked != null, page.texts())
        page.yesButton()?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val chosen = waitUntil(15_000) { HomeWidget.state(app) == WidgetState.CHOSEN }
        val key = AppSettings.string(app, HomeWidget.KEY)
        check("after the driver's yes, the widget is the widget of Home", chosen != null && key.endsWith(FLAT.simpleName), "${HomeWidget.state(app)}, $key")
        if (chosen == null) {
            phone.shell("appwidget grantbind --package ${app.packageName} --user 0")
            choose(FLAT)
            phone.shell("appwidget revokebind --package ${app.packageName} --user 0")
        }
        otherAnswers(page)

        page.show { CarHomeScreen(onBack = {}, onWidget = {}) }
        page.picture("phone-chosen")
        page.checkTexts("the row names the app and the widget, and no sentence", listOf("Made-up apps, Made-up Forecast"), sentences())

        val quiet = choose(QUIET)
        program.runOnMainSync { HomeWidget.showed(app, quiet, something = false) }
        page.show { CarHomeScreen(onBack = {}, onWidget = {}) }
        page.picture("phone-shows-nothing")
        page.checkTexts("for a widget that shows nothing, one sentence says so", listOf(app.getString(R.string.car_widget_silent)), listOf(app.getString(R.string.car_widget_gone)))

        program.runOnMainSync { AppWidgetHost(app, HomeWidget.HOST_ID).deleteAppWidgetId(quiet) }
        page.show { CarHomeScreen(onBack = {}, onWidget = {}) }
        page.picture("phone-gone")
        page.checkTexts(
            "for a widget that is gone, the row says None and one sentence says why",
            listOf(app.getString(R.string.car_widget_none), app.getString(R.string.car_widget_gone)), listOf(app.getString(R.string.car_widget_silent)),
        )
        page.close()

        // A new language makes a new page, so the Arabic pictures get a page of their own.
        phone.setLanguage(ARABIC)
        page.open()
        page.show { CarHomeScreen(onBack = {}, onWidget = {}) }
        page.picture("phone-ar-gone")
        page.checkTexts("in Arabic, the row has its sentence", listOf(app.getString(R.string.car_widget_gone)))
        page.show { CarWidgetScreen(onBack = {}) }
        waitUntil(20_000) { page.has("Made-up Forecast") }
        page.picture("phone-ar-list")
        page.checkTexts("in Arabic, the list has its last row", listOf("Made-up Forecast", app.getString(R.string.car_widget_others)))
    } finally {
        page.close()
        phone.setLanguage(ENGLISH)
    }
}
