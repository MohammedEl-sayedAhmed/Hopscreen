package io.github.mohammedelsayedahmed.hopscreen.settings

import android.content.Context
import io.github.mohammedelsayedahmed.hopscreen.update.UpdateChannel

// The stored values of the update check. They live in the GitHub flavor, so the Play flavor has no update code.

/** Whether the update check runs when the app opens. On until the user turns it off. */
fun AppSettings.updateAutoCheck(context: Context): Boolean =
    prefs(context).getBoolean("update_auto_check", true)

/** Which builds the update check offers. Stable until the user picks another channel. */
internal fun AppSettings.updateChannel(context: Context): UpdateChannel =
    UpdateChannel.fromStored(prefs(context).getString(UpdateChannel.KEY, null))

internal fun AppSettings.setUpdateChannel(context: Context, channel: UpdateChannel) = putString(context, UpdateChannel.KEY, channel.stored)
