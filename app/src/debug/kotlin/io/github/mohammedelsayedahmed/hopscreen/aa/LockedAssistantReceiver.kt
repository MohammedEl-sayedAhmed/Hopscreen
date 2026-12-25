package io.github.mohammedelsayedahmed.hopscreen.aa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PhoneAudioTracker

/**
 * Debug builds only: tells [LockedAssistantWatch] that the phone's own assistant started, and that it
 * ended 2 s later (#204). So the rescue can be tested on a phone whose Android has no audio mode for it.
 * It starts no assistant. The lock state, the screen, the call state and the session are the real ones. So
 * turn the screen on first, as a real assistant does: with a dark screen nothing is sent. Only senders with
 * the DUMP permission (adb shell) can reach it.
 *
 * ```
 * adb shell am broadcast -n io.github.mohammedelsayedahmed.hopscreen/io.github.mohammedelsayedahmed.hopscreen.aa.LockedAssistantReceiver
 * ```
 * Add `--ei ms 5000` for another length.
 */
class LockedAssistantReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        LockedAssistantWatch.onMode(PhoneAudioTracker.MODE_ASSISTANT_CONVERSATION)
        Handler(Looper.getMainLooper()).postDelayed(
            { LockedAssistantWatch.onMode(AudioManager.MODE_NORMAL) },
            intent.getIntExtra("ms", 2_000).toLong(),
        )
    }
}
