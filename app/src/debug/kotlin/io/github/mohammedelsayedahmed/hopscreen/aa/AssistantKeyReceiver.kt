package io.github.mohammedelsayedahmed.hopscreen.aa

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Debug builds only: runs [AaSessionProbe.requestAssistant] from adb, so the voice key can be tested
 * with no car (#141), for example in Car Preview. Only senders with the DUMP permission (adb shell)
 * can reach it.
 *
 * ```
 * adb shell am broadcast -n io.github.mohammedelsayedahmed.hopscreen/io.github.mohammedelsayedahmed.hopscreen.aa.AssistantKeyReceiver
 * ```
 * Add `--ei keycode 231` to send another key code in place of 84, to compare them.
 */
class AssistantKeyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val keycode = intent.getIntExtra("keycode", AaKeys.KEYCODE_SEARCH)
        AaSessionProbe.requestAssistant(context, "debug", keycode)
    }
}
