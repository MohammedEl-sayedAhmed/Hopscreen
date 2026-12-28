package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/** Our own page can cover Android Auto and go away again, and the video never breaks. */
internal val coverChecks = Section("cover") {
    val rig = rig(true)
    rig.display.showStatus(CarScreen.STARTING)
    rig.startVideo()
    val window = rig.window
    val parts = TestParts()

    openAndCloseManyTimes(rig, parts)
    check("100 covers: one video surface, never lost", rig.surfaces == 1 && rig.lostSurfaces == 0, "surfaces=${rig.surfaces} lost=${rig.lostSurfaces}")
    check("100 covers: the same window", rig.window === window)

    rig.show(parts.bar)
    SystemClock.sleep(1000)
    pictures.save("video-with-a-test-bar", rig.car.bitmap())
    rig.hide(parts.bar)

    coverForLong(rig, parts)

    // Our status pages end the session, in the same window.
    rig.display.showStatus(CarScreen.CLOSED)
    check("a status page ends the video", waitUntil { rig.lostSurfaces == 1 && !rig.hasSurface } != null)
    for (screen in CarScreen.entries) {
        rig.display.showStatus(screen)
        SystemClock.sleep(100)
    }
    check("a status page takes the place of the last video picture", waitUntil { rig.car.number == null } != null)
    rig.startVideo()
    check(
        "a new session gets one new surface, in the same window",
        rig.surfaces == 2 && rig.lostSurfaces == 1 && rig.window === window, "surfaces=${rig.surfaces} lost=${rig.lostSurfaces}",
    )
    rig.end()
}

private fun Bench.openAndCloseManyTimes(rig: CarRig, parts: TestParts) {
    val covers = mutableListOf<Long?>()
    val uncovers = mutableListOf<Long?>()
    repeat(100) { round ->
        rig.show(parts.home)
        covers += waitUntil(2000) { rig.car.showsHome }
        SystemClock.sleep(50)
        rig.hide(parts.home)
        uncovers += waitUntil(2000) { rig.car.number != null }
        if (round % 10 == 0) {
            rig.show(parts.bar)
            SystemClock.sleep(60)
            rig.hide(parts.bar)
        }
    }
    check("100 covers: the page came each time", null !in covers, times(covers))
    check("100 covers: the video came back each time", null !in uncovers, times(uncovers))
}

private fun times(all: List<Long?>): String {
    val known = all.filterNotNull().sorted()
    return if (known.isEmpty()) "never" else "first ${all[0]} ms, middle ${known[known.size / 2]} ms, longest ${known.last()} ms, missing ${all.size - known.size}"
}

/** The limits are wide, because an emulator on a shared machine is slow and its speed changes. A real break is far outside them. */
private fun Bench.coverForLong(rig: CarRig, parts: TestParts) {
    fun drawnIn8s(): Int {
        val before = rig.drawn
        SystemClock.sleep(8000)
        return rig.drawn - before
    }
    val open = drawnIn8s()
    rig.show(parts.home)
    waitUntil { rig.car.showsHome }
    val first = rig.car.pictures
    val covered = drawnIn8s()
    val without = rig.car.seen.drop(first).count { !it.home }
    check("the page stays for 8 s", rig.car.showsHome && without == 0, "${rig.car.pictures - first} pictures, $without without the page")
    check("the video goes on below the page", covered > open * 0.5, "pictures in 8 s: covered=$covered open=$open")
    rig.hide(parts.home)
    val ms = rig.waitForVideo()
    val behind = rig.car.number?.let { rig.drawn - it }
    check("the newest video picture is back", behind != null && behind <= covered / 4, "after $ms ms, $behind pictures behind")
    check("the video surface stayed", rig.lostSurfaces == 0)
}
