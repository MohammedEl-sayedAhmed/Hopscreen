package io.github.mohammedelsayedahmed.hopscreen.voice

/** One activity that answers the voice request (`ACTION_VOICE_COMMAND`). */
internal data class VoiceApp(val packageName: String, val className: String, val priority: Int = 0)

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
internal enum class PressPlan { SETUP_CHECK, SEND_KEY, MICROPHONE_FIRST, PASS_ON }

/** Where a press goes that Hopscreen does not answer. */
internal sealed interface PassOn {
    object Nobody : PassOn
    data class To(val app: VoiceApp) : PassOn
    object Chooser : PassOn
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

    /** [setupCheck] is true for the request that the setting itself makes. */
    fun plan(setupCheck: Boolean, sessionTakesKeys: Boolean, mic: VoiceMic): PressPlan = when {
        setupCheck -> PressPlan.SETUP_CHECK
        !sessionTakesKeys -> PressPlan.PASS_ON
        mic == VoiceMic.MISSING -> PressPlan.MICROPHONE_FIRST
        else -> PressPlan.SEND_KEY
    }

    /**
     * Picks from [others], the apps that answer apart from Hopscreen. As Android does, only those with
     * the highest priority count. [assistant] is the package of the phone's assistant app, if known.
     */
    fun passOn(others: List<VoiceApp>, assistant: String?): PassOn {
        val top = others.maxOfOrNull { it.priority } ?: return PassOn.Nobody
        val first = others.filter { it.priority == top }
        val app = first.singleOrNull() ?: first.firstOrNull { it.packageName == assistant }
        return if (app == null) PassOn.Chooser else PassOn.To(app)
    }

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
    fun setup(on: Boolean, winner: VoiceWinner, choseHopscreen: Boolean): VoiceSetup = when {
        !on -> VoiceSetup.OFF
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

    /** The log line at the start of a car session. Package names only. */
    fun answeringLine(answering: List<VoiceApp>, winner: VoiceWinner): String {
        val packages = answering.map { it.packageName }.distinct()
        val name = when (winner) {
            VoiceWinner.None -> "nobody"
            VoiceWinner.Hopscreen -> "Hopscreen"
            VoiceWinner.Chooser -> "the chooser"
            is VoiceWinner.Other -> winner.packageName
        }
        return "voice request: ${packages.size} app(s) answer $packages, winner: $name"
    }
}
