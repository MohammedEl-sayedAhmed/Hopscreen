package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.app.Instrumentation
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/** What a section works with: the phone, the car screens that it opens, the pictures and the report. */
internal class Bench(val program: Instrumentation, private val report: Report) {
    val app: Context = program.targetContext.applicationContext
    val phone = Phone(program, app, ::say)
    val pictures = Pictures(app)

    /** The car's side reads its pictures on this thread. */
    val carThread = Handler(HandlerThread("car").also { it.start() }.looper)
    private val rigs = mutableListOf<CarRig>()
    private val changedSettings = mutableSetOf<String>()

    fun say(line: String) = report.say(line)
    fun check(name: String, ok: Boolean, detail: Any = "") = report.check(name, ok, detail)

    /** Opens a car screen, with the switch "New car screen" [on] or off. [cleanUp] closes it when the section did not. */
    fun rig(on: Boolean, width: Int = 1760, height: Int = 720) = CarRig(this, on, width, height).also { rigs += it }

    /** Changes one setting of the app, or removes it with null. [cleanUp] removes it too, so the next section gets a fresh app. */
    fun setting(key: String, value: Any?) {
        changedSettings += key
        AppSettings.sharedPreferences(app).edit().apply {
            when (value) {
                null -> remove(key)
                is Boolean -> putBoolean(key, value)
                else -> putString(key, value as String)
            }
        }.commit()
    }

    fun cleanUp() {
        rigs.forEach { it.end() }
        rigs.clear()
        for (key in changedSettings.toList()) setting(key, null)
        changedSettings.clear()
        phone.restore()
    }
}

/** Waits until [what] is true. Gives the time that it took, or null when [limitMs] is over. */
internal fun waitUntil(limitMs: Long = 25_000, what: () -> Boolean): Long? {
    val start = SystemClock.uptimeMillis()
    while (!what()) {
        if (SystemClock.uptimeMillis() - start > limitMs) return null
        SystemClock.sleep(2)
    }
    return SystemClock.uptimeMillis() - start
}
