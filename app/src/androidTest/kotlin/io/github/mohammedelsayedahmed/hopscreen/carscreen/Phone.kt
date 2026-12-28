package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Instrumentation
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import io.github.mohammedelsayedahmed.hopscreen.video.CarStatusPreviewActivity
import java.io.InputStream

/** The settings of the phone that the checks change. */
internal class Phone(private val program: Instrumentation, private val app: Context, private val say: (String) -> Unit) {
    val hasAppLanguages = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    private var languageChanged = false
    private var front: Activity? = null
    private var hasPlace = false

    fun shell(command: String): String = read(command) { it.readBytes().decodeToString() }

    /** Runs [command] and gives its output to [use], for an output that is too large for one text. */
    fun <T> read(command: String, use: (InputStream) -> T): T =
        ParcelFileDescriptor.AutoCloseInputStream(program.uiAutomation.executeShellCommand(command)).use(use)

    /** Sets the clock to the start of a minute, so that two pictures of one page show the same time. */
    fun setClock() = setClock(FULL_MINUTE + 4000)

    fun setClock(timeMs: Long) {
        shell("cmd alarm set-time $timeMs")
        SystemClock.sleep(1000)
    }

    /** The language of the whole phone. Android has no public way to set it. */
    @SuppressLint("PrivateApi")
    fun setLanguage(tag: String) {
        languageChanged = true
        val automation = program.uiAutomation
        automation.adoptShellPermissionIdentity()
        try {
            Class.forName("com.android.internal.app.LocalePicker").getMethod("updateLocales", LocaleList::class.java)
                .invoke(null, LocaleList.forLanguageTags(tag))
        } finally {
            // On Android 10, the shell's permissions replace the app's own ones.
            automation.dropShellPermissionIdentity()
        }
        waitForLanguage(tag)
    }

    /** The language of this app only, from Android 13 on. */
    @SuppressLint("NewApi")
    fun setAppLanguage(tag: String) {
        languageChanged = true
        app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        waitForLanguage(tag)
    }

    /**
     * Puts a page of the app in front on the phone. Android gives the location, and the keys of a headset, only to an
     * app that the user sees. In the car, the app's service has that right.
     */
    fun openApp() {
        if (front != null) return
        shell("svc power stayon true")
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        val intent = Intent(app, CarStatusPreviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        front = program.startActivitySync(intent)
    }

    /** Puts the phone at a place where it is day or night at [FULL_MINUTE]. Needs [openApp]. */
    fun moveTo(day: Boolean) {
        val locations = app.getSystemService(LocationManager::class.java)
        if (!hasPlace) {
            for (name in listOf("COARSE_LOCATION", "FINE_LOCATION")) {
                shell("pm grant ${app.packageName} android.permission.ACCESS_$name")
                shell("appops set --uid ${app.packageName} $name allow")
            }
            shell("appops set ${app.packageName} android:mock_location allow")
            shell("settings put secure location_mode 3")
            locations.addTestProvider(PROVIDER, false, false, false, false, true, true, true, 1, 1)
            locations.setTestProviderEnabled(PROVIDER, true)
            hasPlace = true
        }
        locations.setTestProviderLocation(PROVIDER, Location(PROVIDER).apply {
            latitude = 10.0
            longitude = if (day) 1.0 else 179.0
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        })
    }

    fun restore() {
        restoreLanguage()
        front?.let { page ->
            program.runOnMainSync { page.finish() }
            // The page was wide. Android is busy until the phone has turned back.
            val screen = app.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            val turned = waitUntil(10_000) { page.isDestroyed && screen.rotation == Surface.ROTATION_0 }
            if (turned == null) say("INFO the phone did not turn back in 10 s")
            SystemClock.sleep(2000)
        }
        front = null
        if (hasPlace) app.getSystemService(LocationManager::class.java).removeTestProvider(PROVIDER)
        hasPlace = false
    }

    @SuppressLint("NewApi")
    private fun restoreLanguage() {
        if (!languageChanged) return
        if (hasAppLanguages) app.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.getEmptyLocaleList()
        setLanguage("en-US")
        languageChanged = false
    }

    private fun waitForLanguage(tag: String) {
        checkNotNull(waitUntil { app.resources.configuration.locales[0].toLanguageTag() == tag }) {
            "the language is ${app.resources.configuration.locales} and not $tag"
        }
        SystemClock.sleep(700)
    }

    companion object {
        /** The start of a minute: 28 December 2026, 07:24 UTC. */
        const val FULL_MINUTE = 1_798_442_640_000
        private const val PROVIDER = LocationManager.GPS_PROVIDER
    }
}
