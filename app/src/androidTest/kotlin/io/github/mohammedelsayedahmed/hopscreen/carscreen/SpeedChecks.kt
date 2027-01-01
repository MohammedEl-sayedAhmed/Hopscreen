package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.content.Intent
import android.graphics.Rect
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import io.github.mohammedelsayedahmed.hopscreen.MainActivity
import io.github.mohammedelsayedahmed.hopscreen.carui.Place
import io.github.mohammedelsayedahmed.hopscreen.carui.TripLines
import io.github.mohammedelsayedahmed.hopscreen.drive.Drive
import io.github.mohammedelsayedahmed.hopscreen.drive.DriveReading
import io.github.mohammedelsayedahmed.hopscreen.drive.GpsValue
import io.github.mohammedelsayedahmed.hopscreen.drive.TripCost
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.CarHomeScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.HopscreenTheme
import java.io.File
import java.util.Locale

/**
 * The card with the speed and the trip on Home (#261): its looks with made-up drives, the two numbers of the cost on
 * the phone, the phone's own GPS from the first value to the end of the link, and what may not reach a log or a file.
 */
internal val speedChecks = Section("speed") {
    try {
        for (language in listOf(ENGLISH, ARABIC)) {
            phone.setLanguage(language)
            for (look in looks(language)) driveCard(look)
        }
    } finally {
        // The next section gets the phone's own GPS again.
        Drive.use(null)
    }
    phone.setLanguage(ENGLISH)
    phonePage()
    phoneGps()
    val secrets = PRIVATE.map { (name, text) -> Secret(name, text) }
    searchKnows("the place and the typed numbers", secrets, PRIVATE.values.joinToString(" ").toByteArray())
    // The name of a field is not private: the app writes it into its own log when the driver changes the number.
    staysPrivate("the place or a typed number", secrets, written = "car_home.fuel_use")
}

/** The wide screen by day and by night, and each narrow one by day. */
private fun looks(language: String) =
    listOf(Look(1760, 720, language, night = false), Look(1760, 720, language, night = true)) +
        SCREENS.drop(1).map { (width, height) -> Look(width, height, language, night = false) }

/** A drive that is made up: the check owns the clock and the GPS values, so each picture has known numbers. */
private class MadeUpDrive {
    private var nowMs = 1_000_000L
    private var metres = 0.0
    private var onValue: ((GpsValue) -> Unit)? = null
    var allowed = true

    val reading = DriveReading(
        object : DriveReading.Gps {
            override fun allowed() = allowed
            override fun start(onValue: (GpsValue) -> Unit): Boolean {
                this@MadeUpDrive.onValue = onValue
                return true
            }

            override fun stop() {
                onValue = null
            }
        },
        { nowMs },
        // The clock stands still between two steps, so no speed gets old.
        object : DriveReading.Timer {
            override fun after(ms: Long, run: () -> Unit) = Unit
            override fun cancel() = Unit
        },
    )
    val reads get() = onValue != null

    /** Time goes on with no GPS value. */
    fun wait(seconds: Int) {
        nowMs += seconds * 1000L
    }

    /** One value each second at [kmh], north along a line in the desert. */
    fun drive(seconds: Int, kmh: Double) = repeat(seconds) {
        nowMs += 1000
        metres += kmh / 3.6
        onValue?.invoke(GpsValue(nowMs, 24.0 + metres / METRES_PER_DEGREE, 25.0, (kmh / 3.6).toFloat(), 5f))
    }
}

/** Home with the card in one look. The wide and the narrowest screen also get the states that a person must see. */
private fun Bench.driveCard(look: Look) {
    val drive = MadeUpDrive()
    Drive.use(drive.reading)
    setting(AppSettings.KEY_FUEL_USE, "7.5")
    setting(AppSettings.KEY_FUEL_PRICE, "19.25")
    // English gets a typed name. Arabic gets the currency of the phone's region.
    setting(AppSettings.KEY_TRIP_CURRENCY, if (look.arabic) null else "EGP")
    val currency = TripCost.currencyName(AppSettings.tripCurrency(app), Locale.forLanguageTag(look.language), Locale.forLanguageTag(look.language))
    val screen = BarRig(this, look.width, look.height)
    val rig = screen.rig
    nightLook(look.night)
    phone.setClock()
    val states = look.width == 1760 && !look.night || look.width == 800
    val link = Any()

    check("$look: no GPS without a car link", !drive.reads)
    drive.reading.linkStarted(link)
    screen.startVideo()
    screen.openHome()
    check("$look: the GPS runs with the link and Home", drive.reads)
    val start = rig.car.still()
    if (states) pictures.save("speed-${look.name}-1-no-value", start)
    check("$look: no speed before the first value", drive.reading.now.value.speedKmh == null)

    // 12.4 km in 26 minutes: a wait in traffic with no GPS, then 64 km/h.
    val trip = rig.car.after {
        drive.wait(26 * 60 - 690)
        drive.drive(699, 64.0)
    }
    pictures.save("speed-${look.name}-2-trip", trip)
    val now = drive.reading.now.value
    check("$look: the speed and the distance of the made-up drive", now.speedKmh == 64 && now.tripMetres == 12_400)
    val lines = TripLines.of(now.tripMetres, drive.reading.tripMs(), AppSettings.fuelUse(app), AppSettings.fuelPrice(app), currency)
    check("$look: the time and the cost of the made-up drive", lines == TripLines("12.4", 0, 26, "18 $currency".trim()))
    val changed = changedBox(start, trip)
    check("$look: only the card changes with the drive", changed != null && rig.home.drive.holds(changed, rig), "$changed")

    if (states) {
        // The card reads the two numbers again with a new distance.
        setting(AppSettings.KEY_FUEL_PRICE, null)
        val noCost = rig.car.after { drive.drive(6, 64.0) }
        pictures.save("speed-${look.name}-3-no-cost", noCost)
        check("$look: no cost without the price", differentPixels(trip, noCost) > 0 && AppSettings.fuelPrice(app) == null)

        setting(AppSettings.KEY_FUEL_PRICE, "19.25")
        val long = rig.car.after {
            drive.wait(6900)
            drive.drive(2635, 120.0)
        }
        pictures.save("speed-${look.name}-4-long", long)
        val far = drive.reading.now.value
        val (hours, minutes) = TripCost.hoursAndMinutes(drive.reading.tripMs())
        check("$look: the long made-up drive", far.tripMetres / 1000 == 100 && hours == 3 && minutes == 5)

        drive.allowed = false
        val none = rig.car.after { drive.reading.homeOnScreen(true) }
        pictures.save("speed-${look.name}-5-no-permission", none)
        check("$look: no reading and no trip without the permission", !drive.reads && !drive.reading.now.value.allowed)
        drive.allowed = true
        drive.reading.homeOnScreen(true)
    }

    check("$look: the GPS still runs before the link ends", drive.reads)
    drive.reading.linkEnded(link)
    check("$look: the GPS stops with the link", !drive.reads && drive.reading.now.value.speedKmh == null)
    rig.end()
}

/** True when [box], in pixels, is inside this place. One pixel more at each side is only rounding. */
private fun Place.holds(box: Rect, rig: CarRig): Boolean {
    val scale = rig.units.scale
    return box.left >= x * scale - 1 && box.top >= y * scale - 1 && box.right <= right * scale + 1 && box.bottom <= bottom * scale + 1
}

/**
 * The phone's own GPS, with a made-up provider in the desert: the request starts with the link, the speed and the
 * way come from its values, the speed goes away 5 seconds after the last one, and the request ends with the link.
 */
private fun Bench.phoneGps() {
    phone.openApp()
    phone.moveTo(day = true)
    val screen = BarRig(this, 1760, 720)
    val rig = screen.rig
    nightLook(false)
    // The clock of the phone jumps here. The reading does not use it.
    phone.setClock()
    val reading = Drive.of(app)
    val link = Any()
    val before = requests()
    reading.linkStarted(link)
    screen.startVideo()
    screen.openHome()
    val during = requests("during")
    check("the app asks the phone for the GPS while the link runs", before == 0 && during > 0, "$before then $during")

    val locations = app.getSystemService(LocationManager::class.java)
    var metres = 0.0
    repeat(10) {
        metres += 20.0
        locations.setTestProviderLocation(GPS, Location(GPS).apply {
            latitude = PLACE_LATITUDE + metres / METRES_PER_DEGREE
            longitude = PLACE_LONGITUDE
            accuracy = 4f
            speed = 20f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        })
        SystemClock.sleep(1000)
    }
    val now = reading.now.value
    // No line of the check names a value: the app keeps its own log lines, and the run looks for values in them.
    check("the phone's GPS gives the speed", now.speedKmh == 72)
    check("the phone's GPS gives the way", now.tripMetres in 100..200)
    pictures.save("speed-phone-gps", rig.car.bitmap())
    val gone = waitUntil(12_000) { reading.now.value.speedKmh == null }
    check("the speed goes away 5 seconds after the last value", gone != null && gone in 2500..7000, "after $gone ms")

    reading.linkEnded(link)
    val stopped = waitUntil(10_000) { requests() == 0 }
    check("the request ends with the link, within 10 seconds", stopped != null, "after $stopped ms, ${requests("after")} then")
    rig.end()
}

/**
 * How many lines of the phone's location service name a running request of this app. The service also keeps a list
 * of past events, which does not count. [keep] writes the text beside the pictures, for a person.
 */
private fun Bench.requests(keep: String? = null): Int {
    val text = phone.shell("dumpsys location")
    if (keep != null) File(app.filesDir, "car-screen/location-service-$keep.txt").writeText(text)
    return text.substringBefore("Event Log:").lines().count { app.packageName in it && "Request[" in it }
}

/** The Home page of the phone with the two numbers, and a number that a person types with a comma. */
private fun Bench.phonePage() {
    setting("setup_complete", true)
    // A new app has no location permission, and the page says what the car then does not show.
    openPage().let { page ->
        pictures.save("phone-home-page-en-no-location", program.uiAutomation.takeScreenshot())
        program.runOnMainSync { page.finish() }
    }
    phone.shell("pm grant ${app.packageName} android.permission.ACCESS_FINE_LOCATION")
    for (language in listOf(ENGLISH, ARABIC)) {
        phone.setLanguage(language)
        setting(AppSettings.KEY_FUEL_USE, "7.5")
        setting(AppSettings.KEY_FUEL_PRICE, "19.25")
        val page = openPage()
        pictures.save("phone-home-page-${language.take(2)}", program.uiAutomation.takeScreenshot())
        program.runOnMainSync { page.finish() }
    }
    phone.setLanguage(ENGLISH)
    setting(AppSettings.KEY_FUEL_USE, null)
    setting(AppSettings.KEY_FUEL_PRICE, null)
    val page = openPage()
    val fields = fields().size
    check("the page has the three fields", fields == 3, fields)
    if (fields == 3) {
        type(0, TYPED_FUEL_USE)
        type(1, TYPED_PRICE)
        // The first field gets the focus again, so the second one saves its number.
        tap(0)
        SystemClock.sleep(800)
        check("a typed number with a comma is saved", AppSettings.fuelUse(app) == 93.517 && AppSettings.fuelPrice(app) == 31847.62)
        pictures.save("phone-home-page-typed", program.uiAutomation.takeScreenshot())
    }
    program.runOnMainSync { page.finish() }
    // The numbers go when the page is gone. A page that still closes can write the one of its field again.
    checkNotNull(waitUntil(20_000) { page.isDestroyed }) { "the page did not close" }
    setting(AppSettings.KEY_FUEL_USE, null)
    setting(AppSettings.KEY_FUEL_PRICE, null)
}

private fun Bench.openPage(): ComponentActivity {
    val page = program.startActivitySync(
        Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
    ) as ComponentActivity
    program.runOnMainSync { page.setContent { HopscreenTheme { CarHomeScreen(onBack = {}) } } }
    program.waitForIdleSync()
    SystemClock.sleep(1500)
    return page
}

/** The places of the text fields on the phone's screen, from the top. */
private fun Bench.fields(): List<Rect> {
    val found = mutableListOf<Rect>()
    fun walk(node: AccessibilityNodeInfo?) {
        node ?: return
        if (node.isEditable) found += Rect().also(node::getBoundsInScreen)
        for (i in 0 until node.childCount) walk(node.getChild(i))
    }
    walk(program.uiAutomation.rootInActiveWindow)
    return found.sortedBy { it.top }
}

/** The keyboard moves the page, so the place of a field is read each time. */
private fun Bench.tap(field: Int) = fields()[field].let { phone.shell("input tap ${it.centerX()} ${it.centerY()}") }

private fun Bench.type(field: Int, text: String) {
    tap(field)
    SystemClock.sleep(1000)
    phone.shell("input text $text")
    SystemClock.sleep(500)
}

private const val GPS = LocationManager.GPS_PROVIDER

/** A made-up place in the desert. */
private const val PLACE_LATITUDE = 24.111222
private const val PLACE_LONGITUDE = 25.333444
private const val METRES_PER_DEGREE = 111_195.0

private const val TYPED_FUEL_USE = "93,517"
private const val TYPED_PRICE = "31847,62"

/**
 * What no log and no file may have: the place of the first GPS value of [phoneGps], and both numbers as typed and as
 * stored. A time in the system log, such as 07:24:25.333, cannot look like one of them.
 */
private val PRIVATE = mapOf(
    "the latitude" to "24.1114", "the longitude" to "25.3334",
    "the typed fuel use" to TYPED_FUEL_USE, "the stored fuel use" to "93.517",
    "the typed price" to TYPED_PRICE, "the stored price" to "31847.62",
)
