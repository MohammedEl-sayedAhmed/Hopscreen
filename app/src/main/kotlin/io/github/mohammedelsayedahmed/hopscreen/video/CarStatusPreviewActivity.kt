package io.github.mohammedelsayedahmed.hopscreen.video

import android.app.Activity
import android.os.Bundle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog

/**
 * Shows one car status page on the phone, full screen, so the look can be checked with no car.
 * Opened from Developer tools. The page is the extra [EXTRA_PAGE], the name of a [CarScreen].
 */
class CarStatusPreviewActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra(EXTRA_PAGE)
            ?.let { name -> CarScreen.entries.firstOrNull { it.name == name } }
            ?: CarScreen.WAITING
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        setContentView(CarStatusView(this, screen) {})
    }

    override fun onBackPressed() {
        ActivityLog.tap("back", "from=car_status_preview")
        finish()
    }

    companion object {
        const val EXTRA_PAGE = "page"
    }
}
