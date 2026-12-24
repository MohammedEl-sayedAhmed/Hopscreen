package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PhoneAudioTracker.Output
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.PhoneAudioTracker.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #131: what the phone-audio log writes while its watch runs, and only on a change. */
class PhoneAudioTrackerTest {

    private val lines = mutableListOf<String>()
    private val tracker = PhoneAudioTracker { lines += it }

    // Device IDs are made up and large, so a test can tell they never reach a line.
    private val earpiece = Output(9001, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)
    private val speaker = Output(9002, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
    private val a2dp = Output(9003, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
    private val sco = Output(9004, AudioDeviceInfo.TYPE_BLUETOOTH_SCO)

    private val musicOnCar = Player(AudioAttributes.USAGE_MEDIA, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
    private val guidanceOnCar = Player(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)

    private fun startWithCar() = tracker.start(listOf(earpiece, speaker, a2dp), AudioManager.MODE_NORMAL, listOf(musicOnCar))

    @Test
    fun `the start line has outputs, mode and players`() {
        startWithCar()

        assertEquals("phone audio watch started: outputs: A2DP, earpiece, speaker; mode: normal; players: media on A2DP", lines.single())
    }

    @Test
    fun `the first device callback repeats the known outputs and logs nothing`() {
        startWithCar()
        tracker.outputsAdded(listOf(earpiece, speaker, a2dp))

        assertEquals(1, lines.size)
    }

    @Test
    fun `an output that comes and goes gets one line each`() {
        tracker.start(listOf(earpiece, speaker), AudioManager.MODE_NORMAL, emptyList())
        tracker.outputsAdded(listOf(a2dp, a2dp))
        tracker.outputsRemoved(listOf(a2dp))
        tracker.outputsRemoved(listOf(a2dp)) // already gone

        assertEquals(
            listOf(
                "phone audio watch started: outputs: earpiece, speaker; mode: normal; players: none",
                "audio output added: A2DP (now: A2DP, earpiece, speaker)",
                "audio output removed: A2DP (now: earpiece, speaker)",
            ),
            lines,
        )
    }

    @Test
    fun `players are logged when the summary changes`() {
        startWithCar()
        tracker.players(listOf(musicOnCar)) // same as at the start
        tracker.players(listOf(musicOnCar, guidanceOnCar))
        tracker.players(listOf(guidanceOnCar, musicOnCar)) // same set, other order
        tracker.players(emptyList())
        tracker.players(listOf(Player(AudioAttributes.USAGE_MEDIA, null), Player(AudioAttributes.USAGE_MEDIA, null)))

        assertEquals(
            listOf("players: media on A2DP, navigation on A2DP", "players: none", "players: media x2"),
            lines.drop(1),
        )
    }

    @Test
    fun `noisy and mode changes`() {
        startWithCar()
        tracker.noisy()
        tracker.mode(AudioManager.MODE_NORMAL) // no change
        tracker.mode(AudioManager.MODE_IN_CALL)
        tracker.mode(AudioManager.MODE_IN_CALL)
        tracker.mode(AudioManager.MODE_NORMAL)

        assertEquals(
            listOf(
                "audio becoming noisy: Android tells music apps to pause (outputs: A2DP, earpiece, speaker)",
                "audio mode: in call",
                "audio mode: normal",
            ),
            lines.drop(1),
        )
    }

    @Test
    fun `nothing is logged outside a session`() {
        tracker.outputsAdded(listOf(a2dp))
        tracker.players(listOf(musicOnCar))
        tracker.noisy()
        tracker.mode(AudioManager.MODE_IN_CALL)
        tracker.stop()
        assertTrue(lines.isEmpty())

        startWithCar()
        tracker.stop()
        tracker.stop()
        tracker.outputsRemoved(listOf(a2dp))
        tracker.noisy()
        assertEquals(listOf("phone audio watch stopped: the car link is down"), lines.drop(1))
    }

    @Test
    fun `a new session starts from its own snapshot`() {
        startWithCar()
        tracker.stop()
        tracker.start(listOf(speaker, sco), AudioManager.MODE_IN_COMMUNICATION, emptyList())
        tracker.outputsAdded(listOf(a2dp))

        assertEquals("phone audio watch started: outputs: SCO, speaker; mode: in communication; players: none", lines[2])
        assertEquals("audio output added: A2DP (now: A2DP, SCO, speaker)", lines[3])
    }

    @Test
    fun `each new car session logs a fresh snapshot and the change rules start from it`() {
        startWithCar()
        // The cable is pulled and plugged in again within 30 s: the same watch, a new car session.
        tracker.snapshot(listOf(earpiece, speaker), AudioManager.MODE_NORMAL, emptyList())
        tracker.outputsAdded(listOf(a2dp))
        tracker.players(emptyList()) // same as the snapshot
        tracker.snapshot(listOf(earpiece, speaker, a2dp), AudioManager.MODE_IN_CALL, listOf(musicOnCar))
        tracker.mode(AudioManager.MODE_IN_CALL) // same as the snapshot

        assertEquals(
            listOf(
                "car session start: outputs: earpiece, speaker; mode: normal; players: none",
                "audio output added: A2DP (now: A2DP, earpiece, speaker)",
                "car session start: outputs: A2DP, earpiece, speaker; mode: in call; players: media on A2DP",
            ),
            lines.drop(1),
        )
    }

    @Test
    fun `no snapshot outside a watch`() {
        tracker.snapshot(listOf(speaker), AudioManager.MODE_NORMAL, emptyList())
        startWithCar()
        tracker.stop()
        tracker.snapshot(listOf(speaker), AudioManager.MODE_NORMAL, emptyList())

        assertEquals(2, lines.size)
    }

    @Test
    fun `device IDs never reach a line`() {
        startWithCar()
        tracker.outputsAdded(listOf(sco))
        tracker.outputsRemoved(listOf(a2dp))
        tracker.noisy()

        assertFalse(lines.joinToString("\n").contains("900"))
    }

    @Test
    fun `output type names`() {
        val names = mapOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to "A2DP",
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO to "SCO",
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to "speaker",
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE to "earpiece",
            AudioDeviceInfo.TYPE_USB_DEVICE to "USB device",
            AudioDeviceInfo.TYPE_USB_ACCESSORY to "USB accessory",
            AudioDeviceInfo.TYPE_USB_HEADSET to "USB headset",
            AudioDeviceInfo.TYPE_WIRED_HEADSET to "wired headset",
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES to "wired headphones",
            AudioDeviceInfo.TYPE_HEARING_AID to "hearing aid",
            AudioDeviceInfo.TYPE_HDMI to "HDMI",
            AudioDeviceInfo.TYPE_HDMI_ARC to "HDMI ARC",
            AudioDeviceInfo.TYPE_TELEPHONY to "telephony",
            AudioDeviceInfo.TYPE_LINE_ANALOG to "line analog",
            AudioDeviceInfo.TYPE_LINE_DIGITAL to "line digital",
            AudioDeviceInfo.TYPE_AUX_LINE to "aux line",
            AudioDeviceInfo.TYPE_DOCK to "dock",
            AudioDeviceInfo.TYPE_FM to "FM",
            AudioDeviceInfo.TYPE_IP to "IP",
            AudioDeviceInfo.TYPE_BUS to "bus",
            // The numbers below are the AudioDeviceInfo values from API 30 to 34.
            24 to "speaker (safe)",
            25 to "remote submix",
            26 to "BLE headset",
            27 to "BLE speaker",
            29 to "HDMI eARC",
            30 to "BLE broadcast",
            31 to "dock analog",
            99 to "type99",
        )
        names.forEach { (type, name) -> assertEquals(name, PhoneAudioTracker.outputName(type)) }
        assertEquals("SCO x2, speaker", PhoneAudioTracker.typesText(listOf(7, 2, 7)))
        assertEquals("none", PhoneAudioTracker.typesText(emptyList()))
    }

    @Test
    fun `usage and mode names`() {
        val usages = mapOf(
            AudioAttributes.USAGE_UNKNOWN to "unknown",
            AudioAttributes.USAGE_MEDIA to "media",
            AudioAttributes.USAGE_VOICE_COMMUNICATION to "voice call",
            AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING to "call signalling",
            AudioAttributes.USAGE_ALARM to "alarm",
            AudioAttributes.USAGE_NOTIFICATION to "notification",
            AudioAttributes.USAGE_NOTIFICATION_RINGTONE to "ringtone",
            AudioAttributes.USAGE_NOTIFICATION_EVENT to "notification event",
            AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY to "accessibility",
            AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE to "navigation",
            AudioAttributes.USAGE_ASSISTANCE_SONIFICATION to "system sound",
            AudioAttributes.USAGE_GAME to "game",
            AudioAttributes.USAGE_ASSISTANT to "assistant",
            1000 to "usage1000",
        )
        usages.forEach { (usage, name) -> assertEquals(name, PhoneAudioTracker.usageName(usage)) }

        val modes = mapOf(
            AudioManager.MODE_NORMAL to "normal",
            AudioManager.MODE_RINGTONE to "ringtone",
            AudioManager.MODE_IN_CALL to "in call",
            AudioManager.MODE_IN_COMMUNICATION to "in communication",
            4 to "call screening",
            5 to "call redirect",
            6 to "communication redirect",
            7 to "assistant conversation",
            -2 to "mode-2",
        )
        modes.forEach { (mode, name) -> assertEquals(name, PhoneAudioTracker.modeName(mode)) }
    }
}
