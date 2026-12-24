package io.github.mohammedelsayedahmed.hopscreen.service

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.util.Locale

/**
 * Says whether the phone lets a screen of this app show over the lock screen.
 *
 * Android has no such permission: `setShowWhenLocked` is enough. Xiaomi phones (MIUI and HyperOS) have
 * their own switch for each app, "Show on Lock screen". It is off for a new app, and then the phone
 * ignores `setShowWhenLocked`. The switch is a Xiaomi app-op with no public API, so this object reads it
 * by reflection. Any error gives [State.UNKNOWN], and the caller must then say nothing to the user.
 */
internal object LockScreenAccess {
    /** Xiaomi's app-op of "Show on Lock screen". */
    const val XIAOMI_OP = 10020

    enum class State(val logName: String) {
        ALLOWED("allowed"),
        OFF("off"),
        UNKNOWN("unknown"),
        NOT_XIAOMI("not a Xiaomi phone"),
    }

    fun state(context: Context): State = state(Build.MANUFACTURER) { op -> checkOp(context, op) }

    /** The state from the phone's maker and [checkOp], which gives the mode of an app-op or throws. */
    fun state(manufacturer: String?, checkOp: (Int) -> Int): State {
        if (!isXiaomi(manufacturer)) return State.NOT_XIAOMI
        return when (runCatching { checkOp(XIAOMI_OP) }.getOrNull()) {
            AppOpsManager.MODE_ALLOWED -> State.ALLOWED
            AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> State.OFF
            else -> State.UNKNOWN
        }
    }

    /** Redmi and POCO phones say `Xiaomi`; the other two names are for a phone that does not. */
    private fun isXiaomi(manufacturer: String?): Boolean {
        val maker = manufacturer.orEmpty().trim().lowercase(Locale.ROOT)
        return listOf("xiaomi", "redmi", "poco").any(maker::startsWith)
    }

    /** `checkOpNoThrow` with an int op is hidden, but Android lets an app call it (`@UnsupportedAppUsage`). */
    private fun checkOp(context: Context, op: Int): Int {
        val int = Int::class.javaPrimitiveType
        return AppOpsManager::class.java.getMethod("checkOpNoThrow", int, int, String::class.java)
            .invoke(context.getSystemService(AppOpsManager::class.java), op, Process.myUid(), context.packageName) as Int
    }

    /**
     * Opens the page with the switch: Xiaomi's permission page of this app, or Android's app details page
     * when the phone does not have it. Returns false when neither opens.
     */
    fun openSettings(context: Context): Boolean = listOf(
        Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", context.packageName),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    ).any { page -> runCatching { context.startActivity(page) }.isSuccess }
}
