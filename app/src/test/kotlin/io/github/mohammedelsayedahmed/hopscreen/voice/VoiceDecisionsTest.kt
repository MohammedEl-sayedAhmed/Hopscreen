package io.github.mohammedelsayedahmed.hopscreen.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `a press with a session sends the key`() {
        assertEquals(PressPlan.SEND_KEY, VoiceDecisions.plan(setupCheck = false, sessionTakesKeys = true, mic = VoiceMic.READY))
        // Nothing can add the microphone here, so the key does not wait.
        assertEquals(PressPlan.SEND_KEY, VoiceDecisions.plan(false, true, VoiceMic.NOT_ALLOWED))
        assertEquals(PressPlan.SEND_KEY, VoiceDecisions.plan(false, true, VoiceMic.NO_SERVICE))
    }

    @Test
    fun `a missing microphone comes before the key`() {
        assertEquals(PressPlan.MICROPHONE_FIRST, VoiceDecisions.plan(false, true, VoiceMic.MISSING))
    }

    @Test
    fun `a press without a session goes on to another app`() {
        VoiceMic.values().forEach { assertEquals(PressPlan.PASS_ON, VoiceDecisions.plan(false, false, it)) }
    }

    @Test
    fun `the request of the setting does nothing else, with or without a session`() {
        assertEquals(PressPlan.SETUP_CHECK, VoiceDecisions.plan(true, true, VoiceMic.MISSING))
        assertEquals(PressPlan.SETUP_CHECK, VoiceDecisions.plan(true, false, VoiceMic.NO_SERVICE))
    }

    @Test
    fun `a press goes on to the one other app`() {
        assertEquals(PassOn.Nobody, VoiceDecisions.passOn(emptyList(), "app.google"))
        assertEquals(PassOn.To(google), VoiceDecisions.passOn(listOf(google), null))
        assertEquals(PassOn.To(google), VoiceDecisions.passOn(listOf(google), "app.maker"))
    }

    @Test
    fun `with more apps the assistant gets the press, else the chooser`() {
        assertEquals(PassOn.To(maker), VoiceDecisions.passOn(listOf(google, maker), "app.maker"))
        assertEquals(PassOn.Chooser, VoiceDecisions.passOn(listOf(google, maker), null))
        assertEquals(PassOn.Chooser, VoiceDecisions.passOn(listOf(google, maker), "app.third"))
    }

    @Test
    fun `only the apps with the highest priority count, as in Android`() {
        val high = maker.copy(priority = 1)
        assertEquals(PassOn.To(high), VoiceDecisions.passOn(listOf(google, high), "app.google"))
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
        assertEquals(VoiceSetup.OFF, VoiceDecisions.setup(on = false, winner = VoiceWinner.Chooser, choseHopscreen = true))
        assertEquals(VoiceSetup.READY, VoiceDecisions.setup(true, VoiceWinner.Hopscreen, choseHopscreen = true))
        assertEquals(VoiceSetup.READY, VoiceDecisions.setup(true, VoiceWinner.Hopscreen, choseHopscreen = false))
        assertEquals(VoiceSetup.OTHER_APP, VoiceDecisions.setup(true, VoiceWinner.Other("app.google"), choseHopscreen = false))
        // The user left the chooser: still one step to do. The user chose Hopscreen and it asks again: no "Always" was saved.
        assertEquals(VoiceSetup.CHOOSE, VoiceDecisions.setup(true, VoiceWinner.Chooser, choseHopscreen = false))
        assertEquals(VoiceSetup.STILL_ASKS, VoiceDecisions.setup(true, VoiceWinner.Chooser, choseHopscreen = true))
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
    fun `the log line names the packages and the winner`() {
        assertEquals(
            "voice request: 2 app(s) answer [app.google, app.maker], winner: the chooser",
            VoiceDecisions.answeringLine(listOf(google, google.copy(className = "Second"), maker), VoiceWinner.Chooser),
        )
        assertEquals("voice request: 0 app(s) answer [], winner: nobody", VoiceDecisions.answeringLine(emptyList(), VoiceWinner.None))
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
