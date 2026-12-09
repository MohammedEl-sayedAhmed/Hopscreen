package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import androidx.core.content.PermissionChecker
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.`when`

/** #131: the phone-audio watchers live while the car link is up, snapshot each car session, and only listen. */
class PhoneAudioWatchTest {

    // --- the car session edge ---

    @Test
    fun `the edge fires once when a link comes up and once when it goes down`() {
        val events = mutableListOf<CarLinkEdge.Event>()
        val edge = CarLinkEdge { events += it }
        val none = ConnectionSnapshot()

        edge(none)
        edge(none.copy(link = CarLink.CABLE))
        edge(none.copy(link = CarLink.CABLE, bytesRead = 1_000, phase = ConnectionPhase.STREAMING))
        edge(none.copy(link = CarLink.WIRELESS))
        edge(none.copy(link = CarLink.NONE))
        edge(none)

        assertEquals(listOf(CarLinkEdge.Event.LINK_UP, CarLinkEdge.Event.LINK_DOWN), events)
    }

    @Test
    fun `each plug and re-plug inside one link is a new car session`() {
        // The shape of the link log of 2026-12-09: a cable session, the cable pulled, plugged in
        // again within 30 s, and cleaned up 30 s after the last pull.
        val events = mutableListOf<CarLinkEdge.Event>()
        val edge = CarLinkEdge { events += it }
        val none = ConnectionSnapshot()
        val cable = none.copy(link = CarLink.CABLE)

        edge(cable)
        edge(cable.copy(phase = ConnectionPhase.ATTACHED))
        edge(cable.copy(phase = ConnectionPhase.ATTACHED, bytesRead = 10)) // still the same session
        edge(cable.copy(phase = ConnectionPhase.STREAMING))
        edge(cable.copy(phase = ConnectionPhase.ERROR))
        edge(cable.copy(phase = ConnectionPhase.ATTACHED)) // the re-plug
        edge(cable.copy(phase = ConnectionPhase.STREAMING))
        edge(cable.copy(phase = ConnectionPhase.ERROR))
        edge(none.copy(phase = ConnectionPhase.ERROR))

        assertEquals(
            listOf(CarLinkEdge.Event.LINK_UP, CarLinkEdge.Event.CAR_ATTACHED, CarLinkEdge.Event.CAR_ATTACHED, CarLinkEdge.Event.LINK_DOWN),
            events,
        )
    }

    @Test
    fun `an attach that comes with the link in one update gives both events in order`() {
        val events = mutableListOf<CarLinkEdge.Event>()
        val edge = CarLinkEdge { events += it }

        edge(ConnectionSnapshot(phase = ConnectionPhase.ATTACHED)) // the USB receiver, before the link is set
        edge(ConnectionSnapshot(phase = ConnectionPhase.ATTACHED, link = CarLink.CABLE))

        assertEquals(listOf(CarLinkEdge.Event.LINK_UP, CarLinkEdge.Event.CAR_ATTACHED), events)
    }

    // --- the Android watcher ---

    private val logger = mock(DiagnosticLogger::class.java)
    private val context = mock(Context::class.java)
    private val audio = mock(AudioManager::class.java)
    private val handler = mock(Handler::class.java)
    private lateinit var filters: MockedConstruction<IntentFilter>
    private lateinit var permissions: MockedStatic<PermissionChecker>

    private fun device(id: Int, type: Int, sink: Boolean = true): AudioDeviceInfo = mock(AudioDeviceInfo::class.java).also {
        `when`(it.id).thenReturn(id)
        `when`(it.type).thenReturn(type)
        `when`(it.isSink).thenReturn(sink)
    }

    private fun player(usage: Int): AudioPlaybackConfiguration {
        val attributes = mock(AudioAttributes::class.java)
        `when`(attributes.usage).thenReturn(usage)
        return mock(AudioPlaybackConfiguration::class.java).also { `when`(it.audioAttributes).thenReturn(attributes) }
    }

    @Before
    fun setUp() {
        // The Android jar of unit tests has no working IntentFilter.
        filters = mockConstruction(IntentFilter::class.java)
        // ContextCompat checks that the app holds its own not-exported-receiver permission, through
        // Android calls that the unit-test jar lacks. The real app declares it (AndroidX core adds it).
        permissions = mockStatic(PermissionChecker::class.java)
        permissions.`when`<Int> { PermissionChecker.checkSelfPermission(any(), anyString()) }
            .thenReturn(PermissionChecker.PERMISSION_GRANTED)
        // Built before the stubbing below: Mockito cannot stub one mock inside the stubbing of another.
        val outputs = arrayOf(device(1, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), device(2, AudioDeviceInfo.TYPE_BUILTIN_MIC, sink = false))
        val players = listOf(player(AudioAttributes.USAGE_MEDIA))
        `when`(context.getSystemService(AudioManager::class.java)).thenReturn(audio)
        // ContextCompat builds the not-exported receiver's permission from the package name.
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.packageName).thenReturn("io.example.test")
        `when`(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)).thenReturn(outputs)
        `when`(audio.mode).thenReturn(AudioManager.MODE_NORMAL)
        `when`(audio.activePlaybackConfigurations).thenReturn(players)
    }

    @After
    fun tearDown() {
        permissions.close()
        filters.close()
    }

    private fun lines(): List<String> = mockingDetails(logger).invocations
        .filter { it.method.name == "log" }
        .map { it.arguments[0] as String }

    /** The arguments of every call of [name] on [mock], in order. */
    private fun calls(mock: Any, name: String): List<Array<Any?>> =
        mockingDetails(mock).invocations.filter { it.method.name == name }.map { it.arguments }

    private fun startedWatch() = PhoneAudioWatch(context, logger, handler).also { it.start() }

    @Test
    fun `start registers each watcher once, on the handler`() {
        val watch = startedWatch()
        watch.start()

        assertEquals(1, calls(audio, "registerAudioDeviceCallback").size)
        assertSame(handler, calls(audio, "registerAudioDeviceCallback").single()[1])
        assertEquals(1, calls(audio, "registerAudioPlaybackCallback").size)
        assertSame(handler, calls(audio, "registerAudioPlaybackCallback").single()[1])
        assertEquals(1, calls(context, "registerReceiver").size)
        assertEquals(listOf("phone audio watch started: outputs: speaker; mode: normal; players: media"), lines())
    }

    @Test
    fun `the noisy receiver is not exported`() {
        startedWatch()

        // Below Android 13 (and in unit tests), ContextCompat makes a not-exported receiver by requiring
        // the app's own signature permission from the sender; an exported one would pass no permission.
        val permission = calls(context, "registerReceiver").single()[2] as String?
        assertTrue("permission: $permission", permission.orEmpty().endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"))
    }

    @Test
    fun `a car attach logs a fresh snapshot only while the watch runs`() {
        val watch = PhoneAudioWatch(context, logger, handler)
        watch.carAttached()
        watch.start()
        watch.carAttached()
        watch.stop()
        watch.carAttached()

        assertEquals(
            listOf(
                "phone audio watch started: outputs: speaker; mode: normal; players: media",
                "car session start: outputs: speaker; mode: normal; players: media",
                "phone audio watch stopped: the car link is down",
            ),
            lines(),
        )
    }

    @Test
    fun `callbacks turn into lines`() {
        startedWatch()
        val devices = calls(audio, "registerAudioDeviceCallback").single()[0] as AudioDeviceCallback
        val playback = calls(audio, "registerAudioPlaybackCallback").single()[0] as AudioManager.AudioPlaybackCallback
        val receiver = calls(context, "registerReceiver").single()[0] as BroadcastReceiver
        val noisy = mock(Intent::class.java).also { `when`(it.action).thenReturn(AudioManager.ACTION_AUDIO_BECOMING_NOISY) }
        val other = mock(Intent::class.java).also { `when`(it.action).thenReturn("some.other.ACTION") }

        devices.onAudioDevicesAdded(arrayOf(device(1, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), device(3, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)))
        playback.onPlaybackConfigChanged(mutableListOf(player(AudioAttributes.USAGE_MEDIA), player(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)))
        receiver.onReceive(context, other)
        receiver.onReceive(context, noisy)
        devices.onAudioDevicesRemoved(arrayOf(device(3, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)))

        assertEquals(
            listOf(
                "audio output added: A2DP (now: A2DP, speaker)",
                "players: media, navigation",
                "audio becoming noisy: Android tells music apps to pause (outputs: A2DP, speaker)",
                "audio output removed: A2DP (now: speaker)",
            ),
            lines().drop(1),
        )
    }

    @Test
    fun `stop unregisters every watcher, and later callbacks log nothing`() {
        val watch = startedWatch()
        val devices = calls(audio, "registerAudioDeviceCallback").single()[0] as AudioDeviceCallback
        val playback = calls(audio, "registerAudioPlaybackCallback").single()[0]
        val receiver = calls(context, "registerReceiver").single()[0]

        watch.stop()
        watch.stop()
        devices.onAudioDevicesAdded(arrayOf(device(3, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)))

        assertSame(devices, calls(audio, "unregisterAudioDeviceCallback").single()[0])
        assertSame(playback, calls(audio, "unregisterAudioPlaybackCallback").single()[0])
        assertSame(receiver, calls(context, "unregisterReceiver").single()[0])
        assertEquals("phone audio watch stopped: the car link is down", lines().last())
        assertEquals(2, lines().size)
    }

    @Test
    fun `a watcher that fails is logged and the others still start`() {
        doThrow(IllegalStateException("made up")).`when`(audio).registerAudioPlaybackCallback(any(), any())

        startedWatch()

        assertTrue("phone audio player watch failed: IllegalStateException" in lines())
        assertEquals(1, calls(audio, "registerAudioDeviceCallback").size)
        assertEquals(1, calls(context, "registerReceiver").size)
    }

    @Test
    fun `the watcher never changes the sound`() {
        val watch = startedWatch()
        watch.stop()

        val changing = listOf(
            "requestAudioFocus", "abandonAudioFocusRequest", "abandonAudioFocus", "setMode", "setStreamVolume",
            "adjustStreamVolume", "setSpeakerphoneOn", "setCommunicationDevice", "startBluetoothSco", "dispatchMediaKeyEvent",
        )
        val called = mockingDetails(audio).invocations.map { it.method.name }
        assertTrue("called: $called", called.none { it in changing })
    }
}
