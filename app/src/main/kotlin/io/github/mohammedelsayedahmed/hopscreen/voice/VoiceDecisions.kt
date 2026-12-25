package io.github.mohammedelsayedahmed.hopscreen.voice

import io.github.mohammedelsayedahmed.hopscreen.service.LockScreenAccess

/** One activity that answers the voice request (`ACTION_VOICE_COMMAND`). */
internal data class VoiceApp(val packageName: String, val className: String)

/** Who gets the voice request when the button is pressed. */
internal sealed interface VoiceWinner {
    object None : VoiceWinner
    object Hopscreen : VoiceWinner
    /** Android asks which app to use, at each press. */
    object Chooser : VoiceWinner
    data class Other(val packageName: String) : VoiceWinner
}

/** Whether the link service can give Android Auto the microphone while no app screen shows. */
internal enum class VoiceMic {
    READY,
    /** The service started on a locked phone: a call from a visible screen can still add the microphone. */
    MISSING,
    /** The user did not allow the microphone, so no call can add it. */
    NOT_ALLOWED,
    NO_SERVICE,
}

/** What the link service says when a press asks it for the microphone type. */
internal enum class MicAnswer {
    ADDED,
    /** Android refused, or no link service runs that can take the type. */
    REFUSED,
    /** No screen of this app is on top, so the service did not ask Android. */
    NOT_ON_TOP,
}

/** What one press does. */
internal enum class PressPlan {
    SETUP_CHECK,
    SEND_KEY,
    MICROPHONE_FIRST,
    /** No Android Auto session: stop answering, so that the next press goes to the other voice apps. */
    NO_SESSION,
}

/**
 * When Hopscreen answers the voice request (#141, AgDR-0023). Outside these times only the other voice
 * apps of the phone answer it. The default is the state at the start of the process: a crash can leave the
 * activity on, and nothing here says so.
 */
internal data class VoiceSwitch(
    /** Android Auto connected in this car link, and the link has not ended. A gap inside the link does not count. */
    val session: Boolean = false,
    /** In this car link, another app or the chooser won the request, or nobody looked yet who wins. */
    val lost: Boolean = false,
    /** The setting's screen shows the step in Android's chooser. */
    val setup: Boolean = false,
) {
    fun answers(setting: Boolean): Boolean = setting && (setup || (session && !lost))

    fun connected() = copy(session = true, lost = false)

    fun linkEnded() = copy(session = false, lost = false)

    /** Not before a look says that Hopscreen wins: another app can be the saved choice. */
    fun turnedOn() = copy(lost = true)

    fun looked(result: VoiceSetup) = copy(setup = result == VoiceSetup.CHOOSE, lost = result != VoiceSetup.READY)
}

/** What the setting shows after a look at [VoiceWinner]. */
internal enum class VoiceSetup {
    OFF,
    READY,
    /** One step for the user: choose Hopscreen, then Always. */
    CHOOSE,
    /** The user chose Hopscreen and Android still asks: turn the button off again. */
    STILL_ASKS,
    /** Another app is the saved choice. */
    OTHER_APP,
}

/** The decisions of the voice button (#141, AgDR-0023), with no Android in them. */
internal object VoiceDecisions {

    /**
     * [setupCheck] is true for the request that the setting itself makes. [covered] is a locked phone or
     * a dark screen. [lockScreen] is asked only when a missing microphone needs a screen on such a phone:
     * when the phone never shows that screen, the key does not wait for it.
     */
    fun plan(
        setupCheck: Boolean,
        sessionTakesKeys: Boolean,
        mic: VoiceMic,
        covered: Boolean,
        lockScreen: () -> LockScreenAccess.State,
    ): PressPlan = when {
        setupCheck -> PressPlan.SETUP_CHECK
        !sessionTakesKeys -> PressPlan.NO_SESSION
        mic != VoiceMic.MISSING -> PressPlan.SEND_KEY
        covered && lockScreen() == LockScreenAccess.State.OFF -> PressPlan.SEND_KEY
        else -> PressPlan.MICROPHONE_FIRST
    }

    /**
     * True when the user saved one of several other apps as the choice, while Hopscreen did not answer.
     * Android drops that choice as soon as Hopscreen answers, so Hopscreen must not start to.
     */
    fun userChoseOther(winnerWithoutHopscreen: VoiceWinner, otherApps: Int): Boolean =
        winnerWithoutHopscreen is VoiceWinner.Other && otherApps > 1

    /**
     * [resolved] is the activity that Android would start now, and [answering] all that answer. An
     * activity that is not one of them is the chooser: its name differs between phone makers.
     */
    fun winner(resolved: VoiceApp?, answering: List<VoiceApp>, ownPackage: String): VoiceWinner = when {
        resolved == null -> VoiceWinner.None
        resolved.packageName == ownPackage -> VoiceWinner.Hopscreen
        answering.any { it.packageName == resolved.packageName && it.className == resolved.className } ->
            VoiceWinner.Other(resolved.packageName)
        else -> VoiceWinner.Chooser
    }

    /** [choseHopscreen] is true when the user chose Hopscreen in the chooser that the setting opened. */
    fun setup(winner: VoiceWinner, choseHopscreen: Boolean): VoiceSetup = when {
        winner == VoiceWinner.Hopscreen -> VoiceSetup.READY
        winner is VoiceWinner.Other -> VoiceSetup.OTHER_APP
        choseHopscreen -> VoiceSetup.STILL_ASKS
        else -> VoiceSetup.CHOOSE
    }

    /** The microphone types of Android's foreground services exist from Android 11. */
    private const val MIC_RULE_SDK = 30

    /**
     * [serviceRuns] is a link service in the foreground, [micTypeHeld] its microphone type.
     * Android 14 and later refuse the type to a start with no app screen in front. Android 11 to 13
     * give the type but no sound, so there [askedInFront] decides: the service asked for the type
     * at least once while an app screen was on top.
     */
    fun mic(sdkInt: Int, allowed: Boolean, serviceRuns: Boolean, micTypeHeld: Boolean, askedInFront: Boolean): VoiceMic = when {
        !allowed -> VoiceMic.NOT_ALLOWED
        !serviceRuns -> VoiceMic.NO_SERVICE
        sdkInt < MIC_RULE_SDK -> VoiceMic.READY
        !micTypeHeld -> VoiceMic.MISSING
        sdkInt >= 34 || askedInFront -> VoiceMic.READY
        else -> VoiceMic.MISSING
    }

    /** The log line at the start of a car session. It has only the kind of each app: which apps a user has is private. */
    fun answeringLine(answering: List<VoiceApp>, winner: VoiceWinner, ownPackage: String): String {
        fun kind(packageName: String) = when {
            packageName == ownPackage -> "Hopscreen"
            packageName.startsWith("com.google.android.") -> "Google"
            else -> "another app"
        }
        val apps = answering.map { it.packageName }.distinct().map(::kind)
        val name = when (winner) {
            VoiceWinner.None -> "nobody"
            VoiceWinner.Hopscreen -> "Hopscreen"
            VoiceWinner.Chooser -> "the app list"
            is VoiceWinner.Other -> kind(winner.packageName)
        }
        return "voice request: ${apps.size} app(s) answer $apps, winner: $name"
    }
}
