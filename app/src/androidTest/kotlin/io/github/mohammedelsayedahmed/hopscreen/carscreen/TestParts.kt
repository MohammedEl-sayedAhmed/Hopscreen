package io.github.mohammedelsayedahmed.hopscreen.carscreen

import android.view.Gravity
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import io.github.mohammedelsayedahmed.hopscreen.video.CarPart
import java.util.concurrent.atomic.AtomicInteger

/** Two plain parts for the layer above the video: one that covers the whole screen, and a bar at the left. They count their taps. */
internal class TestParts {
    val homeTaps = AtomicInteger()
    val barTaps = AtomicInteger()

    /** The bar draws again when this changes. */
    val barNumber = mutableIntStateOf(0)

    val home = CarPart { context ->
        ComposeView(context).apply {
            setContent { Box(Modifier.fillMaxSize().background(Color(HOME_COLOUR)).clickable { homeTaps.incrementAndGet() }) }
        }
    }

    val bar = CarPart { context ->
        ComposeView(context).apply {
            layoutParams = FrameLayout.LayoutParams(BAR_WIDTH, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START)
            setContent {
                Box(Modifier.fillMaxSize().background(Color.Blue).clickable { barTaps.incrementAndGet() }) { Text("${barNumber.intValue}") }
            }
        }
    }

    companion object {
        /** A colour that no page and no video picture has. */
        const val HOME_COLOUR = 0xFFFF00FF.toInt()
        const val BAR_WIDTH = 128
    }
}
