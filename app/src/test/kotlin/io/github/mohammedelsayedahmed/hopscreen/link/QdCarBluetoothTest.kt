package io.github.mohammedelsayedahmed.hopscreen.link

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails

/**
 * #131: the car's `BT_ADDR` command gets one readable line, without the address, and no other
 * effect. The messages have the shape of the QDLink logs; the address is made up.
 */
class QdCarBluetoothTest {

    private val logger = mock(DiagnosticLogger::class.java)
    private val host = FakeMirrorHost()
    private val qd = QdTransport(mock(UsbAccessoryConnection::class.java), logger, host) {}

    private val address = "C0:FF:EE:12:34:56"

    private fun cmd(json: String) {
        val frame = QdFrames.json(QdFrames.TYPE_CMD, json)
        qd.feed(frame, frame.size)
    }

    private fun btAddr(status: Int, needAutoConnect: Int) =
        """{"CMD":"BT_ADDR","PARA":{"BluetoothStatus":$status,"BluetoothAddr":"$address","NeedAutoConnect":$needAutoConnect}}"""

    /** Every line given to the logger, in order. */
    private fun logged(): List<String> = mockingDetails(logger).invocations
        .filter { it.method.name == "log" }
        .map { it.arguments[0] as String }

    @Test
    fun `BT_ADDR logs status and NeedAutoConnect`() {
        cmd(btAddr(status = 0, needAutoConnect = 1))
        cmd(btAddr(status = 0, needAutoConnect = 0))

        val readable = logged().filter { it.startsWith("car bluetooth:") }
        assertEquals(listOf("car bluetooth: status=0 needAutoConnect=1", "car bluetooth: status=0 needAutoConnect=0"), readable)
    }

    @Test
    fun `the readable line never holds the address`() {
        cmd(btAddr(status = 0, needAutoConnect = 0))

        val readable = logged().single { it.startsWith("car bluetooth:") }
        assertFalse(address in readable)
        assertFalse("C0FFEE" in readable.replace(":", "").uppercase())
    }

    @Test
    fun `each BT_ADDR hands NeedAutoConnect to the session, and nothing that is not a number`() {
        val seen = mutableListOf<Int?>()
        val session = object : MirrorHost by host {
            override fun onCarBluetooth(needAutoConnect: Int?) {
                seen += needAutoConnect
            }
        }
        val qd = QdTransport(mock(UsbAccessoryConnection::class.java), logger, session) {}
        for (json in listOf(btAddr(0, 1), btAddr(0, 0), """{"CMD":"BT_ADDR"}""", """{"CMD":"BT_ADDR","PARA":{"NeedAutoConnect":"$address"}}""")) {
            QdFrames.json(QdFrames.TYPE_CMD, json).let { qd.feed(it, it.size) }
        }

        assertEquals(listOf(1, 0, null, null), seen)
    }

    @Test
    fun `BT_ADDR sends nothing and changes nothing on the host`() {
        cmd(btAddr(status = 0, needAutoConnect = 0))

        assertEquals(0, host.shownCalls)
        assertEquals(0, host.startVideoCalls)
        assertTrue(host.opened.isEmpty())
        assertFalse("no reply is logged as sent", logged().any { it.startsWith("QD TX") })
    }

    @Test
    fun `odd values give a placeholder, never their text`() {
        assertEquals(
            "car bluetooth: status=missing needAutoConnect=missing",
            QdTransport.carBluetoothLine(JSONObject()),
        )
        assertEquals(
            "car bluetooth: status=1 needAutoConnect=other",
            QdTransport.carBluetoothLine(JSONObject().put("BluetoothStatus", "1").put("NeedAutoConnect", address)),
        )
        assertEquals(
            "car bluetooth: status=other needAutoConnect=true",
            QdTransport.carBluetoothLine(JSONObject().put("BluetoothStatus", JSONObject().put("a", 1)).put("NeedAutoConnect", true)),
        )
        assertEquals(
            "car bluetooth: status=missing needAutoConnect=1",
            QdTransport.carBluetoothLine(JSONObject().put("BluetoothStatus", JSONObject.NULL).put("NeedAutoConnect", 1)),
        )
    }

    @Test
    fun `BT_ADDR without PARA still logs one line`() {
        cmd("""{"CMD":"BT_ADDR"}""")

        assertEquals("car bluetooth: status=missing needAutoConnect=missing", logged().single { it.startsWith("car bluetooth:") })
    }
}
