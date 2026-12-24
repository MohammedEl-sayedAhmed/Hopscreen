package io.github.mohammedelsayedahmed.hopscreen.voice

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.Settings
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger

/**
 * The car's voice button (#141, AgDR-0023). The car sends it over Bluetooth, and Android then starts
 * an activity with `ACTION_VOICE_COMMAND`. While the setting is on, [VoiceCommandActivity] answers that.
 *
 * The setting has no stored value: it is the state of that component, so the two can never differ.
 */
internal object VoiceButton {
    /** Marks the request that the setting makes, so the driver can choose Hopscreen without a press. */
    private const val EXTRA_SETUP = "io.github.mohammedelsayedahmed.hopscreen.extra.VOICE_SETUP"

    /** `Settings.Secure.ASSISTANT`, which the SDK does not name: the component of the assistant app. */
    private const val SECURE_ASSISTANT = "assistant"

    /** True after the user chose Hopscreen in the chooser that [setupIntent] opened. Main thread only. */
    var choseHopscreen = false
        private set

    private fun component(context: Context) = ComponentName(context, VoiceCommandActivity::class.java)

    fun isOn(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun turn(context: Context, on: Boolean) {
        choseHopscreen = false
        // DEFAULT is off: the manifest disables the activity.
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        context.packageManager.setComponentEnabledSetting(component(context), state, PackageManager.DONT_KILL_APP)
        logger(context).log("voice button: turned ${if (on) "on" else "off"}")
    }

    /** What the setting shows now, and the winner that it comes from. */
    fun look(context: Context): Pair<VoiceSetup, VoiceWinner> {
        val winner = winner(context, answering(context))
        return VoiceDecisions.setup(isOn(context), winner, choseHopscreen) to winner
    }

    /** The request that opens the chooser with "Always". Its answer goes nowhere: see [isSetup]. */
    fun setupIntent(): Intent {
        choseHopscreen = false
        return Intent(Intent.ACTION_VOICE_COMMAND).putExtra(EXTRA_SETUP, true)
    }

    /** Any app can send broken extras; reading them then throws, and it is no request of ours. */
    fun isSetup(intent: Intent): Boolean = runCatching { intent.getBooleanExtra(EXTRA_SETUP, false) }.getOrDefault(false)

    fun hopscreenChosen() {
        choseHopscreen = true
    }

    /** Logs who answers the voice request. Another app that was added or removed can change it between two drives. */
    fun logAnswering(context: Context) {
        val app = context.applicationContext
        Thread({
            runCatching {
                val apps = answering(app)
                logger(app).log("${VoiceDecisions.answeringLine(apps, winner(app, apps))}, setting on=${isOn(app)}")
            }.onFailure { logger(app).log("voice request: could not read who answers: $it") }
        }, "VoiceButton-check").start()
    }

    /**
     * Gives [request] to the app that would get it without Hopscreen, with its extras. Only the action
     * and the extras go on: no data, no flags and no grants from the sender. Returns what happened, for the log.
     */
    fun passOn(context: Context, request: Intent): String {
        val others = answering(context).filter { it.packageName != context.packageName }
        val next = Intent(request).apply {
            action = Intent.ACTION_VOICE_COMMAND
            setDataAndType(null, null)
            clipData = null
            selector = null
            `package` = null
            component = null
            categories?.toList()?.forEach(::removeCategory)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val (target, name) = when (val to = VoiceDecisions.passOn(others, assistantPackage(context))) {
            PassOn.Nobody -> return "no other app answers"
            is PassOn.To -> next.setClassName(to.app.packageName, to.app.className) to to.app.packageName
            PassOn.Chooser -> Intent.createChooser(next, null)
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(component(context)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) to "the chooser"
        }
        return try {
            context.startActivity(target)
            "passed on to $name"
        } catch (e: ActivityNotFoundException) {
            "could not pass on to $name: not found"
        } catch (e: SecurityException) {
            "could not pass on to $name: refused"
        }
    }

    /** The name of [packageName] as the launcher shows it, or the package name itself. */
    fun appName(context: Context, packageName: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    private fun answering(context: Context): List<VoiceApp> =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_VOICE_COMMAND), PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.activityInfo.exported }
            .map(::voiceApp)

    private fun winner(context: Context, answering: List<VoiceApp>): VoiceWinner {
        val resolved = context.packageManager.resolveActivity(Intent(Intent.ACTION_VOICE_COMMAND), PackageManager.MATCH_DEFAULT_ONLY)
        return VoiceDecisions.winner(resolved?.let(::voiceApp), answering, context.packageName)
    }

    private fun voiceApp(info: ResolveInfo) = VoiceApp(info.activityInfo.packageName, info.activityInfo.name, info.priority)

    /** The phone may refuse to tell (a phone maker's own rule); then the chooser decides. */
    private fun assistantPackage(context: Context): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, SECURE_ASSISTANT)?.let(ComponentName::unflattenFromString)?.packageName
    }.getOrNull()

    fun logger(context: Context) = DiagnosticLogger(context.applicationContext, "aa-voice")
}
