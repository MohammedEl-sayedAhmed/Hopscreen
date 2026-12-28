package io.github.mohammedelsayedahmed.hopscreen.video

import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.mohammedelsayedahmed.hopscreen.carui.CarCalls
import io.github.mohammedelsayedahmed.hopscreen.carui.CarPage
import io.github.mohammedelsayedahmed.hopscreen.carui.CarUnits
import io.github.mohammedelsayedahmed.hopscreen.carui.HomePage
import io.github.mohammedelsayedahmed.hopscreen.carui.MusicKeys
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * Shows one car status page on the phone, full screen, so the look can be checked with no car.
 * Opened from Developer tools. The page is the extra [EXTRA_PAGE], the name of a [CarScreen].
 * With the switch "New car screen" on, it shows Home in this state, and its music buttons work.
 */
class CarStatusPreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra(EXTRA_PAGE)
            ?.let { name -> CarScreen.entries.firstOrNull { it.name == name } }
            ?: CarScreen.WAITING
        // Draw under the camera cutout too, as the car's display has none. No inset padding anywhere.
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (AppSettings.newCarScreen(this)) {
            // The new car page has a layout for wide screens only.
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val keys = MusicKeys.of(this)
            val calls = CarCalls.none()
            setContent {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val units = CarUnits(constraints.maxWidth, constraints.maxHeight)
                    if (units.designed) {
                        // No Settings card: this page has no bar, so there would be no way back.
                        CarPage(units) { HomePage(screen, keys, calls, onOpenAa = {}, onAllApps = {}, onSettings = null) }
                    } else {
                        AndroidView({ CarStatusView(it, screen) {} }, Modifier.fillMaxSize())
                    }
                }
            }
        } else {
            setContentView(CarStatusView(this, screen) {})
        }
        // Android 16 no longer calls onBackPressed for an app that targets it, so Back goes through the dispatcher.
        onBackPressedDispatcher.addCallback(this) {
            ActivityLog.tap("back", "from=car_status_preview")
            finish()
        }
    }

    companion object {
        const val EXTRA_PAGE = "page"
    }
}
