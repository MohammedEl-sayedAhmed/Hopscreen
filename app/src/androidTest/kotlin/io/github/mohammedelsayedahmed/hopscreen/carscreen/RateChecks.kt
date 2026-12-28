package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** The new car screen does not cost video pictures. An emulator shows only a large loss: a phone must show the rest. */
internal val rateChecks = Section("rate") {
    measure("warm-up", on = false, bar = false)
    measure("warm-up", on = true, bar = false)
    // The order changes in each block, so that a machine that gets slower during the run favours nobody.
    val rates = "off on bar on off bar bar off on bar on off".split(" ").groupBy({ it }) { measure(it, on = it != "off", bar = it == "bar") }
    val average = rates.mapValues { it.value.average() }
    for (kind in listOf("on", "bar")) {
        val part = average.getValue(kind) / average.getValue("off")
        check("the video rate, $kind against off", part >= LEAST_PART, "%.2f of it, at least %.2f".format(Locale.US, part, LEAST_PART))
    }
}

private const val SECONDS = 6

/** Wide, because the speed of a shared machine changes from second to second. */
private const val LEAST_PART = 0.7

/** New video pictures per second at the car. */
private fun Bench.measure(name: String, on: Boolean, bar: Boolean): Double {
    val rig = rig(on)
    val parts = TestParts()
    rig.startVideo()
    if (bar) rig.show(parts.bar)
    SystemClock.sleep(1500)
    val drawings = AtomicInteger()
    rig.window?.window?.let { window ->
        rig.onMain { window.addOnFrameMetricsAvailableListener({ _, _, _ -> drawings.incrementAndGet() }, carThread) }
    }
    val from = rig.drawn
    val start = SystemClock.uptimeMillis()
    repeat(SECONDS) {
        SystemClock.sleep(1000)
        if (bar) rig.onMain { parts.barNumber.intValue++ }
    }
    val seconds = (SystemClock.uptimeMillis() - start) / 1000.0
    val arrived = rig.car.seen.mapNotNull { it.number }.filter { it > from }.distinct().size
    say("INFO %s: %.1f pictures/s drawn, %.1f at the car, window drawn %d times".format(Locale.US, name, (rig.drawn - from) / seconds, arrived / seconds, drawings.get()))
    rig.end()
    return arrived / seconds
}
