// How to add a section, for example for a new page:
//
//  1. Add one file, such as HomeChecks.kt, with one value:
//
//         internal val homeChecks = Section("home") {
//             val rig = rig(on = true)                      // a car screen with the switch "New car screen" on
//             val picture = rig.car.after { rig.display.showStatus(CarScreen.WAITING) }
//             pictures.save("home-waiting", picture)        // for the contact sheet of this screen size
//             check("Home shows the clock", ..., "detail")  // one PASS or FAIL line
//             rig.end()
//         }
//
//  2. Add homeChecks to SECTIONS below. The name of a section has only small letters.
//
// Shared parts for a page of ours: BarRig.kt opens a car screen with the bar and a still Android Auto, HomeOnCar.kt opens
// and taps Home, Looks.kt has the sizes, day, night and Arabic for the pictures, and MadeUpSong.kt has the songs.
// CallScreen.kt has the callers. Their numbers come from the range that is kept free for films, +44 7700 900000 to 900999.
// FakePhone.kt is the phone's side of a real session: use it for what the app sends to Android Auto and gets from it.
// Secrets.kt searches all logs and files for something that must stay private.
//
// At GitHub, the sections run in groups at the same time. A new section runs in the group "rest" by itself. car-screen.yml
// has the other groups: a section that takes more than about 2 minutes gets one of its own there.
//
// The block runs with a Bench (Bench.kt): rig(), phone, pictures, say() and check(). Only made-up songs, names and times
// go into a picture, because everybody can download it. The machine is slow and its speed changes, so wait with
// waitUntil() and not with a fixed time, and give each measured time a wide limit.
package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.app.Instrumentation
import android.os.Bundle
import android.util.Log

/** One group of checks. Each group has its own file. */
internal class Section(val name: String, val run: Bench.() -> Unit)

/** All sections, in the order in which they run. */
private val SECTIONS = listOf(
    pageChecks,
    coverChecks,
    encoderChecks,
    languageChecks,
    touchChecks,
    rateChecks,
    homeChecks,
    songChecks,
    barChecks,
    callChecks,
    callPictures,
    settingsChecks,
    widgetChecks,
)

/**
 * The check program of the car screen (AgDR-0030). It runs inside the app on an emulator, takes the place of the car
 * and of Android Auto, and looks at the pictures that the car would get.
 *
 * `-e only pages,touch` runs only these sections, and `-e except pages,touch` runs all the others. The last
 * line starts with END. Without it, the program did not reach its end: `.github/scripts/car_screen_result.py` then
 * fails the run.
 */
class CarScreenChecks : Instrumentation() {
    private var only: List<String> = emptyList()
    private var except: List<String> = emptyList()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        only = names(arguments, "only")
        except = names(arguments, "except")
        start()
    }

    private fun names(arguments: Bundle?, key: String) = arguments?.getString(key).orEmpty().split(",").filter { it.isNotBlank() }

    override fun onStart() {
        val report = Report(this)
        val bench = Bench(this, report)
        val chosen = SECTIONS.filter { (only.isEmpty() || it.name in only) && it.name !in except }
        for (name in only + except - SECTIONS.map { it.name }.toSet()) report.check("there is a section \"$name\"", false)
        bench.pictures.clear()
        for (section in chosen) {
            report.say("== ${section.name}")
            val before = report.passed + report.failed
            guarded(report, section.name) { section.run(bench) }
            guarded(report, "${section.name}, cleaning up") { bench.cleanUp() }
            if (report.passed + report.failed == before) report.check("${section.name} checks something", false)
        }
        guarded(report, "contact sheets") { bench.pictures.makeSheets() }
        val end = "END sections=${chosen.joinToString(",") { it.name }} passed=${report.passed} failed=${report.failed}\n"
        finish(0, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, end) })
    }

    /** An error ends only its own section, so that one run shows as much as it can. */
    private fun guarded(report: Report, name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            report.check("$name ran to its end", false, Log.getStackTraceString(e))
        }
    }
}
