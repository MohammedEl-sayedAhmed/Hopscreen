package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.app.Instrumentation
import android.os.Bundle
import android.util.Log

/** One group of checks. Each group has its own file. */
internal class Section(val name: String, val run: Bench.() -> Unit)

/** All sections, in the order in which they run. A new section needs one file and one line here. */
private val SECTIONS = listOf(
    pageChecks,
    coverChecks,
    encoderChecks,
    languageChecks,
    touchChecks,
    rateChecks,
)

/**
 * The check program of the car screen (AgDR-0030). It runs inside the app on an emulator, takes the place of the car
 * and of Android Auto, and looks at the pictures that the car would get.
 *
 * `-e only pages,touch` runs only these sections. The last line starts with END. Without it, the program did not
 * reach its end: `.github/scripts/car_screen_result.py` then fails the run.
 */
class CarScreenChecks : Instrumentation() {
    private var only: List<String>? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        only = arguments?.getString("only")?.split(",")?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
        start()
    }

    override fun onStart() {
        val report = Report(this)
        val bench = Bench(this, report)
        val chosen = SECTIONS.filter { only?.contains(it.name) ?: true }
        for (name in only.orEmpty() - SECTIONS.map { it.name }.toSet()) report.check("there is a section \"$name\"", false)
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
