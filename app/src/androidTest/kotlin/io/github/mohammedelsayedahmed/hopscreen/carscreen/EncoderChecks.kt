package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.os.SystemClock
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import io.github.mohammedelsayedahmed.hopscreen.video.CarWindowShape

/** A new encoder surface keeps the window. Only a new size or a new density makes a new one, and exactly one. */
internal val encoderChecks = Section("encoder") {
    newEncoder(stillVideo = false)
    newEncoder(stillVideo = true)
    pageAfterNewSize()
    redraws()
}

private fun Bench.newEncoder(stillVideo: Boolean) {
    val rig = rig(true)
    val parts = TestParts()
    val video = if (stillVideo) "still video" else "moving video"
    rig.startVideo()
    val window = rig.window
    rig.paused = stillVideo
    SystemClock.sleep(300)
    val old = rig.changeCar(1760, 720)
    val ms = rig.waitForVideo()
    check(
        "$video, a new encoder surface: the window and the video stay",
        ms != null && rig.window === window && rig.lostSurfaces == 0 && rig.car.videoFits(), "first picture after $ms ms",
    )
    old.close()
    rig.paused = false

    // Our page shows while the size changes. It must show on the new screen too, with the video below it.
    rig.show(parts.home)
    waitUntil { rig.car.showsHome }
    val before = rig.changeCar(1280, 720)
    waitUntil { rig.windows() >= 2 }
    SystemClock.sleep(3000) // Time for windows that must not come.
    check("$video, a new size: one new window", rig.windows() == 2, "windows=${rig.windows()}")
    check("$video, a new size: our page stays", waitUntil { rig.car.showsHome } != null)
    rig.hide(parts.home)
    rig.waitForVideo()
    check("$video, a new size: the picture fits", rig.car.videoFits() && rig.window?.shape == CarWindowShape(1280, 720, 213), "${rig.window?.shape}")
    check("$video, a new size: one new surface", rig.surfaces == 2 && rig.lostSurfaces == 1, "surfaces=${rig.surfaces} lost=${rig.lostSurfaces}")
    before.close()

    changeSize(rig, video, "a new density", 800, 480, 142, windows = 3)
    pictures.save("video-${if (stillVideo) "still" else "moving"}", rig.car.bitmap())
    // Android may still have its old resources for the first size.
    changeSize(rig, video, "back to the first size", 1760, 720, 213, windows = 4)
    rig.end()
}

private fun Bench.changeSize(rig: CarRig, video: String, what: String, width: Int, height: Int, dpi: Int, windows: Int) {
    val old = rig.changeCar(width, height)
    waitUntil { rig.window?.shape?.width == width && rig.car.number != null }
    SystemClock.sleep(2000)
    check("$video, $what: the picture fits", rig.car.videoFits() && rig.window?.shape == CarWindowShape(width, height, dpi), "${rig.window?.shape}")
    val metrics = rig.window?.videoView?.resources?.displayMetrics
    val seen = metrics?.let { CarWindowShape.of(it) }
    check("$video, $what: the views know the screen", seen == CarWindowShape(width, height, dpi), "$seen")
    check(
        "$video, $what: one window and one surface more",
        rig.windows() == windows && rig.surfaces == windows && rig.lostSurfaces == windows - 1,
        "windows=${rig.windows()} surfaces=${rig.surfaces} lost=${rig.lostSurfaces}",
    )
    old.close()
}

/** Compared with a page that was made for this size from the start. */
private fun Bench.pageAfterNewSize() {
    phone.setClock()
    val fresh = rig(false, 800, 480)
    val right = fresh.car.after { fresh.display.showStatus(CarScreen.NOT_RESPONDING) }
    fresh.end()
    val rig = rig(true)
    rig.car.after { rig.display.showStatus(CarScreen.NOT_RESPONDING) }
    phone.setClock()
    val old = rig.changeCar(800, 480)
    waitUntil { rig.window?.shape?.width == 800 }
    val different = differentPixels(rig.car.still(), right)
    if (different != 0) pictures.save("not-responding-after-a-new-size", rig.car.bitmap())
    check("a page after a new size has the right pixels", different == 0, "$different pixels differ")
    old.close()
    rig.end()
}

/** The encoder needs a fresh picture now and then, also when nothing moves. */
private fun Bench.redraws() {
    fun CarRig.freshPictures(limitMs: Long): Int = (1..5).count {
        val before = car.pictures
        display.redraw()
        waitUntil(limitMs) { car.pictures > before } != null
    }
    for (on in listOf(false, true)) {
        val rig = rig(on)
        rig.display.showStatus(CarScreen.CLOSED)
        rig.car.still()
        val fresh = rig.freshPictures(3000)
        check("a redraw of a still page gives a new picture, switch ${if (on) "on" else "off"}", fresh == 5, "$fresh of 5")
        rig.end()
    }
    val rig = rig(true)
    val parts = TestParts()
    rig.startVideo()
    rig.show(parts.home)
    rig.paused = true
    rig.car.still()
    val fresh = rig.freshPictures(3000)
    check("a redraw of our page over a still video gives a new picture", fresh == 5, "$fresh of 5")
    rig.end()
}
