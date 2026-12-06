package io.github.mohammedelsayedahmed.hopscreen.update

import android.app.Activity
import android.os.Bundle

/**
 * The target of the "Tap to install" notification. It has no screen: it starts the system
 * installer and ends. The notification points at this activity (an explicit intent), because a
 * PendingIntent that wraps the implicit installer intent could go to any app.
 */
class InstallUpdateActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UpdateChecker.openInstaller(this)
        finish()
    }
}
