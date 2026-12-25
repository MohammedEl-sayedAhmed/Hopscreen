package io.github.mohammedelsayedahmed.hopscreen.voice

import io.github.mohammedelsayedahmed.hopscreen.service.LockScreenAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The decisions of the voice button (#141, AgDR-0023). The package names are made up. */
class VoiceDecisionsTest {
    private val own = VoiceApp("app.hopscreen", "Voice")
    private val google = VoiceApp("app.google", "Voice")
    private val maker = VoiceApp("app.maker", "Voice")
    private val chooser = VoiceApp("android", "Resolver")

    private fun plan(
        setupCheck: Boolean,
        sessionTakesKeys: Boolean,
        mic: VoiceMic,
        covered: Boolean = false,
        lockScreen: () -> LockScreenAccess.State = { error("the switch was read") },
    ) = VoiceDecisions.plan(setupCheck, sessionTakesKeys, mic, covered, lockScreen)

    @Test
    fun `a press with a session sends the key`() {
        assertEquals(PressPlan.SEND_KEY, plan(setupCheck = false, sessionTakesKeys = true, mic = VoiceMic.READY))
        // Nothing can add the microphone here, so the key does not wait.
        assertEquals(PressPlan.SEND_KEY, plan(false, true, VoiceMic.NOT_ALLOWED))
        assertEquals(PressPlan.SEND_KEY, plan(false, true, VoiceMic.NO_SERVICE))
    }

    @Test
    fun `a missing microphone comes before the key`() {
        assertEquals(PressPlan.MICROPHONE_FIRST, plan(false, true, VoiceMic.MISSING))
    }

    @Test
    fun `behind the lock screen a missing microphone waits only when the screen can show`() {
        fun covered(access: LockScreenAccess.State) = plan(false, true, VoiceMic.MISSING, covered = true) { access }
        assertEquals(PressPlan.SEND_KEY, covered(LockScreenAccess.State.OFF))
        assertEquals(PressPlan.MICROPHONE_FIRST, covered(LockScreenAccess.State.ALLOWED))
        assertEquals(PressPlan.MICROPHONE_FIRST, covered(LockScreenAccess.State.UNKNOWN))
        assertEquals(PressPlan.MICROPHONE_FIRST, covered(LockScreenAccess.State.NOT_XIAOMI))
    }

    @Test
    fun `the lock screen switch is read only when the plan needs it`() {
        // The switch of plan() fails when it is read.
        assertEquals(PressPlan.MICROPHONE_FIRST, plan(false, true, VoiceMic.MISSING, covered = false))
        assertEquals(PressPlan.SEND_KEY, plan(false, true, VoiceMic.READY, covered = true))
        assertEquals(PressPlan.NO_SESSION, plan(false, false, VoiceMic.MISSING, covered = true))
        assertEquals(PressPlan.SETUP_CHECK, plan(true, true, VoiceMic.MISSING, covered = true))
    }

    @Test
    fun `a press without a session sends nothing`() {
        VoiceMic.values().forEach { assertEquals(PressPlan.NO_SESSION, plan(false, false, it)) }
    }

    @Test
    fun `the request of the setting does nothing else, with or without a session`() {
        assertEquals(PressPlan.SETUP_CHECK, plan(true, true, VoiceMic.MISSING))
        assertEquals(PressPlan.SETUP_CHECK, plan(true, false, VoiceMic.NO_SERVICE))
    }

    @Test
    fun `Hopscreen answers only with the setting on and a session`() {
        val drive = VoiceSwitch().connected()
        assertTrue(drive.answers(setting = true))
        assertFalse(drive.answers(setting = false))
        assertFalse(drive.linkEnded().answers(true))
    }

    @Test
    fun `turned on during a drive, it answers only after a look`() {
        val on = VoiceSwitch().connected().turnedOn()
        assertFalse(on.answers(true))
        assertTrue(on.looked(VoiceSetup.READY).answers(true))
    }

    @Test
    fun `at the start of the process it does not answer`() {
        assertFalse(VoiceSwitch().answers(true))
        assertFalse(VoiceSwitch().answers(false))
    }

    @Test
    fun `when another app wins it does not answer until the next car link`() {
        listOf(VoiceSetup.OTHER_APP, VoiceSetup.STILL_ASKS).forEach { result ->
            val lost = VoiceSwitch().connected().looked(result)
            assertFalse(lost.answers(true))
            assertTrue(lost.linkEnded().connected().answers(true))
            // The driver repaired the choice during the drive.
            assertTrue(lost.looked(VoiceSetup.READY).answers(true))
        }
    }

    @Test
    fun `the setup step answers without a session, and only until it ends`() {
        val step = VoiceSwitch().looked(VoiceSetup.CHOOSE)
        assertTrue(step.answers(true))
        assertFalse(step.answers(false))
        assertFalse(step.copy(setup = false).answers(true))
        // Ready, but no car: the phone works as without Hopscreen.
        assertFalse(step.looked(VoiceSetup.READY).answers(true))
        // The driver left the step undone during a drive: the chooser would still win.
        assertFalse(VoiceSwitch().connected().looked(VoiceSetup.CHOOSE).copy(setup = false).answers(true))
    }

    @Test
    fun `a car link that starts or ends does not stop the setup step`() {
        val step = VoiceSwitch().looked(VoiceSetup.CHOOSE)
        assertTrue(step.connected().answers(true))
        assertTrue(step.connected().linkEnded().answers(true))
    }

    @Test
    fun `the user's own choice of one of several apps stays`() {
        assertTrue(VoiceDecisions.userChoseOther(VoiceWinner.Other("app.google"), otherApps = 2))
        // The only app wins with no choice of the user, and a chooser means that there is none.
        assertFalse(VoiceDecisions.userChoseOther(VoiceWinner.Other("app.google"), otherApps = 1))
        assertFalse(VoiceDecisions.userChoseOther(VoiceWinner.Chooser, otherApps = 2))
        assertFalse(VoiceDecisions.userChoseOther(VoiceWinner.None, otherApps = 0))
    }

    @Test
    fun `who wins the request`() {
        val all = listOf(own, google)
        assertEquals(VoiceWinner.Hopscreen, VoiceDecisions.winner(own, all, own.packageName))
        assertEquals(VoiceWinner.Other("app.google"), VoiceDecisions.winner(google, all, own.packageName))
        assertEquals(VoiceWinner.Chooser, VoiceDecisions.winner(chooser, all, own.packageName))
        assertEquals(VoiceWinner.None, VoiceDecisions.winner(null, emptyList(), own.packageName))
    }

    @Test
    fun `the setting after each result`() {
        assertEquals(VoiceSetup.READY, VoiceDecisions.setup(VoiceWinner.Hopscreen, choseHopscreen = true))
        assertEquals(VoiceSetup.READY, VoiceDecisions.setup(VoiceWinner.Hopscreen, choseHopscreen = false))
        assertEquals(VoiceSetup.OTHER_APP, VoiceDecisions.setup(VoiceWinner.Other("app.google"), choseHopscreen = false))
        // The user left the chooser: still one step to do. The user chose Hopscreen and it asks again: no "Always" was saved.
        assertEquals(VoiceSetup.CHOOSE, VoiceDecisions.setup(VoiceWinner.Chooser, choseHopscreen = false))
        assertEquals(VoiceSetup.STILL_ASKS, VoiceDecisions.setup(VoiceWinner.Chooser, choseHopscreen = true))
    }

    @Test
    fun `Android 14 and later show a missing microphone in the service type`() {
        assertEquals(VoiceMic.MISSING, VoiceDecisions.mic(37, allowed = true, serviceRuns = true, micTypeHeld = false, askedInFront = false))
        assertEquals(VoiceMic.READY, VoiceDecisions.mic(37, true, true, micTypeHeld = true, askedInFront = false))
    }

    @Test
    fun `Android 11 to 13 give the type without sound, so the start decides`() {
        assertEquals(VoiceMic.MISSING, VoiceDecisions.mic(31, true, true, micTypeHeld = true, askedInFront = false))
        assertEquals(VoiceMic.READY, VoiceDecisions.mic(31, true, true, micTypeHeld = true, askedInFront = true))
        assertEquals(VoiceMic.READY, VoiceDecisions.mic(29, true, true, micTypeHeld = false, askedInFront = false))
    }

    @Test
    fun `no permission and no service are not a missing type`() {
        assertEquals(VoiceMic.NOT_ALLOWED, VoiceDecisions.mic(37, allowed = false, serviceRuns = true, micTypeHeld = false, askedInFront = false))
        assertEquals(VoiceMic.NO_SERVICE, VoiceDecisions.mic(37, true, serviceRuns = false, micTypeHeld = false, askedInFront = false))
    }

    @Test
    fun `the log line has the kind of each app and never its name`() {
        val search = VoiceApp("com.google.android.search", "Voice")
        fun line(answering: List<VoiceApp>, winner: VoiceWinner) = VoiceDecisions.answeringLine(answering, winner, own.packageName)
        assertEquals(
            "voice request: 3 app(s) answer [Hopscreen, Google, another app], winner: the app list",
            line(listOf(own, search, search.copy(className = "Second"), maker), VoiceWinner.Chooser),
        )
        assertEquals("voice request: 1 app(s) answer [another app], winner: another app", line(listOf(maker), VoiceWinner.Other(maker.packageName)))
        assertEquals("voice request: 1 app(s) answer [Google], winner: Google", line(listOf(search), VoiceWinner.Other(search.packageName)))
        assertEquals("voice request: 0 app(s) answer [], winner: nobody", line(emptyList(), VoiceWinner.None))
    }

    @Test
    fun `the manifest keeps the activity off and in its own task`() {
        val ns = "http://schemas.android.com/apk/res/android"
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml")).documentElement
        val nodes = doc.getElementsByTagName("activity")
        val voice = (0 until nodes.length).map { nodes.item(it) as Element }
            .single { it.getAttributeNS(ns, "name") == ".voice.VoiceCommandActivity" }
        assertEquals("false", voice.getAttributeNS(ns, "enabled"))
        assertEquals("true", voice.getAttributeNS(ns, "exported"))
        assertEquals("true", voice.getAttributeNS(ns, "excludeFromRecents"))
        assertEquals("", voice.getAttributeNS(ns, "taskAffinity"))
        // The lock screen flags are set in code, only when the microphone is missing.
        assertFalse(voice.hasAttributeNS(ns, "showWhenLocked"))
        assertFalse(voice.hasAttributeNS(ns, "turnScreenOn"))
    }
}
