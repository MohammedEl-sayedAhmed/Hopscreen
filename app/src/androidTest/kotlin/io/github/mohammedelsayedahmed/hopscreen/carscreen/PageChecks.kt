package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.graphics.Bitmap
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/** Each page has the same pixels with the switch "New car screen" on and off. The pictures go into the contact sheets. */
internal val pageChecks = Section("pages") {
    for ((width, height) in listOf(1760 to 720, 800 to 480, 1080 to 1920)) {
        val (off, on) = listOf(false, true).map { on -> pagesOf(rig(on, width, height)) }
        for ((name, picture) in on) {
            val different = differentPixels(off.getValue(name), picture)
            pictures.save(name, picture)
            if (different != 0) pictures.save("$name-switch-off", off.getValue(name))
            check("$name on $width x $height looks the same with the switch on", different == 0, "$different pixels differ")
        }
    }
}

private fun Bench.pagesOf(rig: CarRig): Map<String, Bitmap> = buildMap {
    rig.paused = true
    for (screen in CarScreen.entries) {
        // The clock first, so that no page shows another minute.
        phone.setClock()
        put(screen.name.lowercase().replace('_', '-'), rig.car.after { rig.display.showStatus(screen) })
    }
    put("android-auto-starting", rig.car.after { rig.openAndroidAuto() })
    rig.end()
}
