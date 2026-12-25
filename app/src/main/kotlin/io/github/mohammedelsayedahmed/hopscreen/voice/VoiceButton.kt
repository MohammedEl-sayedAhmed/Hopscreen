package io.github.mohammedelsayedahmed.hopscreen.voice

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings

/**
 * The car's voice button (#141, AgDR-0023). When the car sends it over Bluetooth, Android starts
 * an activity with `ACTION_VOICE_COMMAND`. [VoiceCommandActivity] answers that, but only while
 * [VoiceSwitch] says so: Google refuses a voice request that comes from another app, so Hopscreen
 * cannot take a press and give it back.
 */
internal object VoiceButton {
    /** Marks the request that the setting makes, so the driver can choose Hopscreen without a press. */
    private const val EXTRA_SETUP = "io.github.mohammedelsayedahmed.hopscreen.extra.VOICE_SETUP"

    /** Android's Bluetooth app: the name in plain Android, and the one on phones that get it from Google. */
    private val BLUETOOTH_APPS = setOf("com.android.bluetooth", "com.google.android.bluetooth")

    /** The user id that Android gives to its Bluetooth app, whatever its name is. */
    private const val BLUETOOTH_UID = 1002
    private const val UIDS_PER_USER = 100_000

    private var switch = VoiceSwitch()

    /** The car link of [VoiceSwitch.session]. A replaced link can end after the new one connected. */
    private var link: Any? = null

    /** True after the user chose Hopscreen in the chooser that [setupIntent] opened. */
    private var choseHopscreen = false

    /** A crash or a kill during a drive leaves the activity on. */
    fun processStarted(context: Context) = guarded(context) { apply(context, "process start") }

    /**
     * Android Auto connected in the car link [owner], or opened the channel for keys. After the first call for
     * a link, a call changes nothing, unless a press without a session turned the activity off.
     * [linkUp] is asked under the lock, so a late call for a link that ended does nothing.
     */
    fun connected(context: Context, owner: Any, linkUp: () -> Boolean) = guarded(context) {
        if (!linkUp()) return@guarded
        val first = link !== owner
        if (first) switch = switch.connected()
        link = owner
        val setting = AppSettings.wheelVoiceButton(context)
        if (!first && (!setting || switch.lost || isOn(context))) return@guarded
        val winner = if (setting) winnerWhenOn(context, "car session") else winner(context, answering(context))
        if (setting) switch = switch.copy(lost = winner != VoiceWinner.Hopscreen)
        logger(context).log("${VoiceDecisions.answeringLine(answering(context), winner, context.packageName)}, setting on=$setting")
        apply(context, "another app gets the press")
    }

    fun linkEnded(context: Context, owner: Any) = guarded(context) {
        if (link !== owner) return@guarded
        link = null
        switch = switch.linkEnded()
        apply(context, "car link ended")
    }

    /** Android Auto is away for a moment, or a crash left the activity on. This press is lost; the next one is not. */
    fun pressedWithoutSession(context: Context) = guarded(context) {
        logger(context).log("voice button: no Android Auto session, the press is lost")
        set(context, false, "press without a session")
    }

    /** The user moved the switch of the setting. [look] must come next: it says who wins and what is left to do. */
    @Synchronized
    fun turn(context: Context, on: Boolean) {
        choseHopscreen = false
        AppSettings.setWheelVoiceButton(context, on)
        switch = if (on) switch.turnedOn() else switch.copy(setup = false)
        apply(context, "setting on=$on")
    }

    /**
     * What the setting shows now, and the winner that it comes from. To see who wins, the activity must
     * answer for a moment. It stays on after this only for the step in the chooser or for a car session.
     */
    @Synchronized
    fun look(context: Context): Pair<VoiceSetup, VoiceWinner> {
        if (!AppSettings.wheelVoiceButton(context)) return VoiceSetup.OFF to VoiceWinner.None
        val winner = winnerWhenOn(context, "setting check")
        val result = VoiceDecisions.setup(winner, choseHopscreen)
        // The mark is for one look: a choice that is lost later is a new step, not a failed one.
        choseHopscreen = false
        switch = switch.looked(result)
        // A chooser at each press is worse than no setting.
        if (result == VoiceSetup.STILL_ASKS) turn(context, false) else apply(context, "setting check done")
        return result to winner
    }

    /**
     * Another app covers the setting's screen, or the user left it. Android's chooser is only a sheet over
     * the screen, so the setup step goes on under it. No timer here: Android stops an app in the background.
     */
    fun leftSetup(context: Context) = guarded(context) {
        switch = switch.copy(setup = false)
        apply(context, "setting closed")
    }

    /** The request that opens the chooser with "Always". Its answer goes nowhere: see [isSetup]. */
    @Synchronized
    fun setupIntent(): Intent {
        choseHopscreen = false
        return Intent(Intent.ACTION_VOICE_COMMAND).putExtra(EXTRA_SETUP, true)
    }

    /** Any app can send broken extras; reading them then throws, and it is no request of ours. */
    fun isSetup(intent: Intent): Boolean = runCatching { intent.getBooleanExtra(EXTRA_SETUP, false) }.getOrDefault(false)

    /**
     * For the log only: did Android's Bluetooth app start [activity]? "yes", "no" or "unknown". A sender can
     * write any name into the two extras, so a request with one of them is unknown. So is a sender that
     * Android hides from this app.
     */
    fun fromBluetoothApp(activity: Activity): String = runCatching {
        val named = activity.intent.hasExtra(Intent.EXTRA_REFERRER) || activity.intent.hasExtra(Intent.EXTRA_REFERRER_NAME)
        val sender = if (named) null else activity.referrer?.host
        when {
            sender == null -> "unknown"
            sender in BLUETOOTH_APPS -> "yes"
            activity.packageManager.getPackageUid(sender, 0) % UIDS_PER_USER == BLUETOOTH_UID -> "yes"
            else -> "no"
        }
    }.getOrDefault("unknown")

    @Synchronized
    fun hopscreenChosen() {
        choseHopscreen = true
    }

    /** The name of [packageName] as the launcher shows it, or the package name itself. */
    fun appName(context: Context, packageName: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    /** Turns the activity on and says who wins then. It stays off when that would drop the user's own choice. */
    private fun winnerWhenOn(context: Context, reason: String): VoiceWinner {
        if (!isOn(context)) {
            val others = answering(context)
            val without = winner(context, others)
            if (VoiceDecisions.userChoseOther(without, others.size)) return without
            set(context, true, reason)
        }
        return winner(context, answering(context))
    }

    private fun apply(context: Context, reason: String) = set(context, switch.answers(AppSettings.wheelVoiceButton(context)), reason)

    private fun set(context: Context, on: Boolean, reason: String) {
        if (isOn(context) == on) return
        // DEFAULT is off: the manifest disables the activity.
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        context.packageManager.setComponentEnabledSetting(component(context), state, PackageManager.DONT_KILL_APP)
        logger(context).log("voice button: ${if (on) "answers" else "does not answer"} now ($reason)")
    }

    private fun isOn(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    private fun component(context: Context) = ComponentName(context, VoiceCommandActivity::class.java)

    // These two never ask for disabled components: Android compares the apps it finds with the apps at the
    // time of "Always", and drops the saved choice when they differ.
    private fun answering(context: Context): List<VoiceApp> =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_VOICE_COMMAND), PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.activityInfo.exported }
            .map(::voiceApp)

    private fun winner(context: Context, answering: List<VoiceApp>): VoiceWinner {
        val resolved = context.packageManager.resolveActivity(Intent(Intent.ACTION_VOICE_COMMAND), PackageManager.MATCH_DEFAULT_ONLY)
        return VoiceDecisions.winner(resolved?.let(::voiceApp), answering, context.packageName)
    }

    private fun voiceApp(info: ResolveInfo) = VoiceApp(info.activityInfo.packageName, info.activityInfo.name)

    /** For the calls from the car link and the process start: an error here must not stop those. */
    @Synchronized
    private fun guarded(context: Context, block: () -> Unit) {
        runCatching(block).onFailure { logger(context).log("voice button: could not switch: $it") }
    }

    fun logger(context: Context) = DiagnosticLogger(context.applicationContext, "aa-voice")
}
