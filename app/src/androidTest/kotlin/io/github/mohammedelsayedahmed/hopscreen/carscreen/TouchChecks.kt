package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/** Each finger reaches the side where it went down: our own layer or Android Auto. */
internal val touchChecks = Section("touch") {
    val (off, on) = listOf(false, true).map { on -> rig(on).let { rig -> rig.startVideo(); touchesOfAPinch(rig) to movesInOneSecond(rig).also { rig.end() } } }
    check("the same touches reach Android Auto with the switch on", off.first == on.first && on.first.size >= 19, "${off.first.size} and ${on.first.size} touches")
    // The app sends at most one move in 30 ms, so at most 34. The lower limit is far below that, for a slow machine.
    check("not too many moves reach Android Auto", off.second in 5..34 && on.second in 5..34, "in one second: off=${off.second} on=${on.second}")

    val rig = rig(true)
    val parts = TestParts()
    rig.startVideo()
    rig.show(parts.bar)
    SystemClock.sleep(500)
    fingersOnTheBar(rig, parts)
    fingersOnHome(rig, parts)
    lostEnd(rig)
    rig.hide(parts.bar)
    SystemClock.sleep(300)
    rig.touches.clear()
    val taps = parts.barTaps.get()
    rig.tap(60, 300)
    SystemClock.sleep(200)
    check("a hidden bar takes no touch", rig.touches.size == 2 && parts.barTaps.get() == taps, rig.touches)
    buttonOfClosed(rig)
    rig.end()
    // Without a layout for Home, today's page shows.
    buttonOfClosed(rig(true, 1080, 1920))
}

private fun second(action: Int) = action or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

private fun touchesOfAPinch(rig: CarRig): List<String> {
    for ((x, y) in listOf(0 to 0, 1759 to 0, 0 to 719, 1759 to 719, 880 to 360)) rig.tap(x, y)
    rig.send(MotionEvent.ACTION_DOWN, finger(0, 600, 300))
    rig.send(second(MotionEvent.ACTION_POINTER_DOWN), finger(0, 600, 300), finger(1, 1000, 300))
    for (i in 1..5) {
        SystemClock.sleep(60)
        rig.send(MotionEvent.ACTION_MOVE, finger(0, 600 - i * 10, 300), finger(1, 1000 + i * 10, 300))
    }
    rig.send(MotionEvent.ACTION_POINTER_UP, finger(0, 550, 300), finger(1, 1050, 300))
    rig.send(MotionEvent.ACTION_UP, finger(1, 1050, 300))
    return rig.touches.toList()
}

private fun Bench.movesInOneSecond(rig: CarRig): Int {
    rig.touches.clear()
    rig.send(MotionEvent.ACTION_DOWN, finger(0, 100, 100))
    val end = SystemClock.uptimeMillis() + 1000
    while (SystemClock.uptimeMillis() < end) {
        rig.display.touch(MotionEvent.ACTION_MOVE, listOf(finger(0, 200, 200)))
        SystemClock.sleep(5)
    }
    program.waitForIdleSync()
    rig.send(MotionEvent.ACTION_UP, finger(0, 200, 200))
    return rig.touches.count { it.startsWith("2/") }
}

private fun Bench.fingersOnTheBar(rig: CarRig, parts: TestParts) {
    rig.touches.clear()
    rig.tap(60, 300)
    waitUntil(3000) { parts.barTaps.get() == 1 }
    check("a tap on the bar is a tap there and nothing on the map", parts.barTaps.get() == 1 && rig.touches.isEmpty(), "taps=${parts.barTaps} map=${rig.touches}")

    rig.send(MotionEvent.ACTION_DOWN, finger(0, 60, 300))
    SystemClock.sleep(40)
    rig.send(MotionEvent.ACTION_MOVE, finger(0, 900, 300))
    rig.send(MotionEvent.ACTION_UP, finger(0, 900, 300))
    SystemClock.sleep(200)
    check("a slide from the bar to the map does nothing", parts.barTaps.get() == 1 && rig.touches.isEmpty(), "taps=${parts.barTaps} map=${rig.touches}")

    rig.send(MotionEvent.ACTION_DOWN, finger(0, 60, 300))
    rig.send(second(MotionEvent.ACTION_POINTER_DOWN), finger(0, 60, 300), finger(1, 900, 300))
    rig.send(second(MotionEvent.ACTION_POINTER_UP), finger(0, 60, 300), finger(1, 900, 300))
    rig.send(MotionEvent.ACTION_UP, finger(0, 60, 300))
    waitUntil(3000) { parts.barTaps.get() == 2 }
    check(
        "one finger on the bar and one on the map", parts.barTaps.get() == 2 && rig.touches == listOf("0/0 1:900,300", "1/0 1:900,300"),
        "taps=${parts.barTaps} map=${rig.touches}",
    )
}

private fun Bench.fingersOnHome(rig: CarRig, parts: TestParts) {
    rig.touches.clear()
    rig.send(MotionEvent.ACTION_DOWN, finger(0, 900, 300))
    rig.show(parts.home)
    waitUntil { rig.car.showsHome }
    rig.send(MotionEvent.ACTION_UP, finger(0, 900, 300))
    rig.tap(900, 300)
    waitUntil(3000) { parts.homeTaps.get() == 1 }
    check(
        "our page opens over a finger: the map gets its end, our page gets the next tap",
        rig.touches == listOf("0/0 0:900,300", "1/0 0:900,300") && parts.homeTaps.get() == 1, "taps=${parts.homeTaps} map=${rig.touches}",
    )
    rig.touches.clear()
    rig.tap(1760, 720)
    waitUntil(3000) { parts.homeTaps.get() == 2 }
    check("a tap just past the last pixel stays on our page", rig.touches.isEmpty() && parts.homeTaps.get() == 2, "taps=${parts.homeTaps} map=${rig.touches}")
    rig.hide(parts.home)
    rig.waitForVideo()
}

/** Two fingers are on the map, and the car never sends their end. The next touch is on the bar. */
private fun Bench.lostEnd(rig: CarRig) {
    rig.send(MotionEvent.ACTION_DOWN, finger(0, 600, 300))
    rig.send(second(MotionEvent.ACTION_POINTER_DOWN), finger(0, 600, 300), finger(1, 900, 300))
    rig.touches.clear()
    rig.tap(60, 300)
    SystemClock.sleep(200)
    check("a lost end lifts both fingers on the map", rig.touches == listOf("6/0 0:600,300 1:900,300", "1/0 1:900,300"), rig.touches)
}

private fun Bench.buttonOfClosed(rig: CarRig) {
    rig.car.after { rig.display.showStatus(CarScreen.CLOSED) }
    rig.touches.clear()
    if (rig.units.designed) tapOpenButton(rig) else tapTextButton(rig)
    waitUntil(3000) { rig.openRequests == 1 }
    val name = "the button of the Closed page works on ${rig.car.width} x ${rig.car.height}"
    check(name, rig.openRequests == 1 && rig.touches.isEmpty(), "requests=${rig.openRequests} map=${rig.touches}")
}

/** The button of the start guide on Home. */
private fun tapOpenButton(rig: CarRig) = rig.tapUnits(rig.home.music.let { it.x + it.width / 2 }, 420f)

private fun tapTextButton(rig: CarRig) {
    var x = 0
    var y = 0
    rig.onMain {
        val button = checkNotNull(find(rig.window!!.layer) { it is TextView && it.isClickable }) { "no button on the Closed page" }
        val corner = IntArray(2).also(button::getLocationInWindow)
        x = corner[0] + button.width / 2
        y = corner[1] + button.height / 2
    }
    rig.tap(x, y)
}

/** The first view for which [what] is true, from the bottom up. */
internal fun find(view: View, what: (View) -> Boolean): View? {
    if (what(view)) return view
    if (view !is ViewGroup) return null
    return (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), what) }
}
