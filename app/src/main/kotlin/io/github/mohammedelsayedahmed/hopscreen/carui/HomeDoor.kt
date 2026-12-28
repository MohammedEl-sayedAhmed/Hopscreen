package io.github.mohammedelsayedahmed.hopscreen.carui

import io.github.mohammedelsayedahmed.hopscreen.aa.AaPage
import io.github.mohammedelsayedahmed.hopscreen.aa.CarCall
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen

/** The buttons of our bar. [log] goes into the log, so it never changes. */
internal enum class BarButton(val log: String, val page: AaPage? = null) {
    HOME("home"),
    MAPS("maps", AaPage.MAPS),
    MUSIC("music", AaPage.MUSIC),
    PHONE("phone", AaPage.PHONE),
    VOICE("voice"),
}

/**
 * What the bar shows. [chosen] looks selected. [onHome] says that Home is in front, and [androidAuto] that Android Auto
 * shows a picture, so that it can take a key. [call] is what the Phone button says about the calls, and [timedCall] is
 * the running call whose time stands on that button: the page in front shows neither the call card nor the strip.
 */
internal data class BarLook(
    val chosen: BarButton?,
    val onHome: Boolean,
    val androidAuto: Boolean,
    val call: PhoneCall = PhoneCall.NONE,
    val timedCall: CarCall? = null,
) {
    /** A button that does not work yet looks off. The buttons for the music on the phone stand on Home, so Music works. */
    fun works(button: BarButton) = androidAuto || button == BarButton.HOME || button == BarButton.MUSIC

    /** Home has a large clock of its own. */
    val timeShows get() = !onHome

    /** Home has the music card, which shows the cover. */
    val coverMayShow get() = !onHome && androidAuto
}

/**
 * Which page is in front, and what each tap of ours changes (#250, #253). Without Android Auto, it is always Home. While
 * Android Auto runs, the exit icon and the bar open Home, and "All apps" and the bar close it.
 *
 * [openPage] asks Android Auto for a page and is true when the key went out. [askAssistant] does what the voice button
 * on the wheel does. [log] gets one line for each change of the page in front, with the reason and nothing else.
 */
internal class HomeDoor(
    private val openPage: (AaPage) -> Boolean,
    private val askAssistant: () -> Unit,
    private val log: (String) -> Unit,
) {
    var open = false
        private set

    /** Android Auto's session, or null while none shows. */
    private var session: Any? = null
    private var picture = false

    /** The button of our bar for the page in front. Null when nobody chose the page of Android Auto with the bar. */
    private var chosen: BarButton? = null

    /** What the calls show (#257). A call never changes the page in front. */
    var calls = CallLook.NONE

    private val androidAutoShows get() = session != null && picture

    /**
     * The running call for the strip over Android Auto, or null. Home has the call card, and the Phone page that the
     * driver opened with our bar shows the call itself.
     */
    val strip: CarCall? get() = calls.running.takeIf { androidAutoShows && !open && chosen != BarButton.PHONE }

    val bar
        get() = BarLook(
            chosen, onHome = open, androidAuto = androidAutoShows,
            call = calls.phone, timedCall = calls.running.takeIf { !open && chosen == BarButton.PHONE },
        )

    /** Android Auto does not show. [screen] says why. */
    fun withoutAndroidAuto(screen: CarScreen) {
        session = null
        picture = false
        home("Android Auto is ${screen.name}")
    }

    /** Android Auto shows. A new session comes to the front, and the same one leaves the page as it is. */
    fun withAndroidAuto(session: Any) {
        if (this.session === session) return
        this.session = session
        picture = false
        androidAuto(null, "Android Auto starts")
    }

    /** The first picture of this session shows. */
    fun pictureShows(session: Any) {
        if (this.session === session) picture = true
    }

    fun exitIcon() {
        if (session != null) home("exit icon")
    }

    /** All apps on Home: Android Auto comes to the front with its list of apps. */
    fun allApps() {
        if (session == null) return
        openPage(AaPage.APPS)
        androidAuto(null, "All apps")
    }

    /** A tap on a button of our bar. */
    fun press(button: BarButton) {
        val look = bar
        when {
            !look.works(button) -> return
            button == BarButton.VOICE -> askAssistant()
            button.page == null || !look.androidAuto -> home("${button.log} button")
            // Only a page that Android Auto was asked for looks selected.
            else -> androidAuto(button.takeIf { openPage(button.page) }, "${button.log} button")
        }
    }

    /** The screen has a new size, and Home has no layout for it. */
    fun noLayout() = androidAuto(null, "no layout for this size")

    private fun home(reason: String) {
        chosen = BarButton.HOME
        set(true, reason)
    }

    private fun androidAuto(button: BarButton?, reason: String) {
        chosen = button
        set(false, reason)
    }

    private fun set(open: Boolean, reason: String) {
        if (this.open == open) return
        this.open = open
        log("Home ${if (open) "opens" else "closes"}: $reason")
    }
}
