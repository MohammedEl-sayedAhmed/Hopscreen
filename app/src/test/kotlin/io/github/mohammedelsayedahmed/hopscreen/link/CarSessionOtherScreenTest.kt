package io.github.mohammedelsayedahmed.hopscreen.link

import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Surface
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import io.github.mohammedelsayedahmed.hopscreen.video.CarDisplay
import io.github.mohammedelsayedahmed.hopscreen.video.CarScreen
import io.github.mohammedelsayedahmed.hopscreen.video.CarVideoEncoder
import io.github.mohammedelsayedahmed.hopscreen.video.LivingCarScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.MockedConstruction
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.`when`

/** A session that waits for the next link goes on only when that link shows the same car screen (#253). */
class CarSessionOtherScreenTest {
    private val closeables = mutableListOf<AutoCloseable>()
    private val context = FakeSharedPreferences().context()
    private val running = mock(AaSessionProbe::class.java)
    private lateinit var displays: MockedConstruction<CarDisplay>
    private var linkHasNewScreen = false

    private fun <T : AutoCloseable> T.closeLater() = also { closeables.add(0, it) }

    @Before
    fun setUp() {
        mockStatic(Looper::class.java).closeLater()
        mockStatic(Log::class.java).closeLater()
        val test = Thread.currentThread()
        mockConstruction(Handler::class.java) { handler, _ ->
            // The check of the server runs on a thread of its own. What it finds is not part of this test.
            `when`(handler.post(any())).thenAnswer { if (Thread.currentThread() === test) (it.arguments[0] as Runnable).run(); true }
        }.closeLater()
        mockConstruction(DiagnosticLogger::class.java).closeLater()
        mockConstruction(CarFeatures::class.java).closeLater()
        displays = mockConstruction(CarDisplay::class.java) { display, _ ->
            `when`(display.living).thenReturn(if (linkHasNewScreen) mock(LivingCarScreen::class.java) else null)
            // Closed ends the start on that thread, also on a computer where a program has the server's port.
            `when`(display.screen).thenReturn(CarScreen.CLOSED)
        }.closeLater()
        mockConstruction(CarVideoEncoder::class.java) { encoder, _ ->
            `when`(encoder.inputSurface).thenReturn(mock(Surface::class.java))
        }.closeLater()
        val resources = mock(Resources::class.java)
        `when`(resources.displayMetrics).thenReturn(DisplayMetrics().apply { widthPixels = 1080; heightPixels = 2400; densityDpi = 440 })
        `when`(context.resources).thenReturn(resources)
        `when`(context.applicationContext).thenReturn(context)
        active(running)
    }

    @After
    fun tearDown() {
        active(null)
        CarScreenInfo.update(0, 0)
        ConnectionStateHolder.update { ConnectionSnapshot() }
        closeables.forEach { it.close() }
    }

    private fun active(value: AaSessionProbe?) =
        AaSessionProbe::class.java.getDeclaredField("active").apply { isAccessible = true }.set(null, value)

    private fun calls(mock: Any, name: String) = mockingDetails(mock).invocations.count { it.method.name == name }

    /** A new link, up to its first picture. Gives how often it stopped the running session and how often it showed it. */
    private fun link(newScreen: Boolean, runningHasNewScreen: Boolean): Pair<Int, Int> {
        linkHasNewScreen = newScreen
        `when`(running.forNewScreen).thenReturn(runningHasNewScreen)
        CarSession(context, null) {}.onCaptureConfig(
            CaptureConfig(1760, 720, wantFps = 30, wantEncoder = 0, bitRate = 1, orientation = 0, displayId = 0, supportExtendProtocol = 0),
        )
        return calls(running, "stop") to calls(displays.constructed().single(), "showAa")
    }

    @Test
    fun `a session with the area of the new screen ends when the link shows the old one`() =
        assertEquals(1 to 0, link(newScreen = false, runningHasNewScreen = true))

    @Test
    fun `a session of the old screen ends when the link shows the new one`() =
        assertEquals(1 to 0, link(newScreen = true, runningHasNewScreen = false))

    @Test
    fun `a session of the same screen goes on`() = assertEquals(0 to 1, link(newScreen = true, runningHasNewScreen = true))

    @Test
    fun `without the new screen a session goes on as before`() =
        assertEquals(0 to 1, link(newScreen = false, runningHasNewScreen = false))
}
