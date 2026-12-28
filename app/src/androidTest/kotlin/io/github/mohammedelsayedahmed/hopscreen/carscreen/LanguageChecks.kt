package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.graphics.Bitmap
import android.widget.FrameLayout
import androidx.compose.material3.Text
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.video.CarPart
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/** The car screen follows a new language within one car link: the language of the phone, and the one of this app only. */
internal val languageChecks = Section("language") {
    phone.setLanguage("ar-EG")
    phone.setClock()
    val fresh = rig(false)
    val arabic = fresh.car.after { fresh.display.showStatus(CarScreen.CLOSED) }
    fresh.end()
    pictures.save("closed-arabic", arabic)

    phone.setLanguage("en-US")
    changeLanguage("the phone", arabic, phone::setLanguage)
    if (phone.hasAppLanguages) {
        phone.setLanguage("en-US")
        phone.setAppLanguage("en-US")
        changeLanguage("this app only", arabic, phone::setAppLanguage)
    }
}

private fun Bench.changeLanguage(whose: String, arabic: Bitmap, set: (String) -> Unit) {
    val rig = rig(true)
    rig.car.after { rig.display.showStatus(CarScreen.WAITING) }
    val window = rig.window
    set("ar-EG")
    phone.setClock()
    val page = rig.car.after { rig.display.showStatus(CarScreen.CLOSED) }
    val different = differentPixels(page, arabic)
    if (different != 0) pictures.save("closed-arabic-${whose.replace(' ', '-')}", page)
    check("language of $whose: the page is Arabic, in the same window", different == 0 && rig.window === window, "$different pixels differ")

    val part = TextPart()
    rig.show(part.part)
    rig.startVideo()
    check("language of $whose: a Compose part is Arabic", waitUntil(5000) { part.rightToLeft && "افتح" in part.text } != null, part)
    set("en-US")
    rig.show(part.part)
    check("language of $whose: the part is English again", waitUntil(5000) { !part.rightToLeft && part.text.startsWith("Open") } != null, part)
    check("language of $whose: the video kept its surface and its window", rig.surfaces == 1 && rig.lostSurfaces == 0 && rig.window === window)
    rig.end()
}

/** A part with one text of the app. It tells what it shows. */
private class TextPart {
    @Volatile var text = ""
    @Volatile var rightToLeft = false

    val part = CarPart { context ->
        ComposeView(context).apply {
            layoutParams = FrameLayout.LayoutParams(400, 80)
            setContent {
                text = stringResource(R.string.car_open_aa)
                rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
                Text(text)
            }
        }
    }

    override fun toString() = "\"$text\" rightToLeft=$rightToLeft"
}
