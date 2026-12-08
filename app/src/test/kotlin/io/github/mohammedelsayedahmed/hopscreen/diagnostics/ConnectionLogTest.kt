package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import io.github.mohammedelsayedahmed.hopscreen.connection.CarIdentity
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import android.content.Context
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.wireless.RememberedCar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class ConnectionLogTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `a real change is logged with the code that made it`() {
        val context = mock(Context::class.java)
        `when`(context.getExternalFilesDir(null)).thenReturn(tmp.root)
        DiagnosticLogger.clearAll(context)
        ConnectionLog.start(context)
        ConnectionStateHolder.update { it.copy(lastError = "test error") }
        ConnectionStateHolder.update { it.copy(bytesRead = it.bytesRead + 100) }
        ConnectionStateHolder.update { it.copy(lastError = null) }
        val lines = DiagnosticLogger(context, "test").latestLogFile().readLines().filter { "[link] state " in it && "(by " in it }
        assertEquals(2, lines.size)
        assertTrue(lines[0], lines[0].endsWith("error: null -> test error (by ConnectionLogTest.a real change is logged with the code that made it:${lineOf("lastError = \"test error\"")})"))
    }

    /** The line number of [text] in this file, so the test does not break when lines move. */
    private fun lineOf(text: String) =
        java.io.File("src/test/kotlin/io/github/mohammedelsayedahmed/hopscreen/diagnostics/ConnectionLogTest.kt").readLines().indexOfFirst { text in it } + 1

    @Test
    fun `only the byte counters changed - nothing to log`() {
        assertNull(ConnectionLog.describe(ConnectionSnapshot(), ConnectionSnapshot(bytesRead = 512, bytesWritten = 9_000)))
    }

    @Test
    fun `each changed field shows old and new value`() {
        val before = ConnectionSnapshot(wireless = WirelessPhase.SEARCHING, target = RememberedCar("UNI-K", "aa:bb:cc:dd:ee:ff"))
        val after = before.copy(phase = ConnectionPhase.STREAMING, link = CarLink.WIRELESS, wireless = WirelessPhase.IDLE, carName = "UNI-K")
        assertEquals(
            "phase: DISCONNECTED -> STREAMING, link: NONE -> WIRELESS, wireless: SEARCHING -> IDLE, car: null -> UNI-K",
            ConnectionLog.describe(before, after),
        )
    }

    @Test
    fun `the car-picture flag flip is logged, and no flag change adds no part`() {
        val linked = ConnectionSnapshot(phase = ConnectionPhase.STREAMING, link = CarLink.CABLE)
        assertEquals("car shows picture: false -> true", ConnectionLog.describe(linked, linked.copy(carShowsPicture = true)))
        assertEquals("car shows picture: true -> false", ConnectionLog.describe(linked.copy(carShowsPicture = true), linked))
        assertEquals("error: null -> x", ConnectionLog.describe(linked, linked.copy(lastError = "x")))
    }

    @Test
    fun `a car name the driver typed is logged as its length only`() {
        val before = ConnectionSnapshot(carName = "Geely Emgrand", carIdentity = CarIdentity("003/2CC/107", "Geely Emgrand", fromUser = false, confirmed = false))
        val after = before.copy(carName = "Ahmed's car", carIdentity = CarIdentity("003/2CC/107", "Geely Emgrand", fromUser = true, confirmed = true))
        assertEquals(
            "car: Geely Emgrand -> (name set by user, 11 chars), car name confirmed: false -> true",
            ConnectionLog.describe(before, after),
        )
    }

    @Test
    fun `an error and the accessory show as text`() {
        val after = ConnectionSnapshot(phase = ConnectionPhase.ERROR, lastError = "read failed: EIO", accessoryManufacturer = "Neusoft", accessoryModel = "QDriveLink")
        assertEquals(
            "phase: DISCONNECTED -> ERROR, error: null -> read failed: EIO, accessory: null -> Neusoft/QDriveLink",
            ConnectionLog.describe(ConnectionSnapshot(), after),
        )
    }
}
