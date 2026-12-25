package io.github.mohammedelsayedahmed.hopscreen.link

import android.content.Context
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import io.github.mohammedelsayedahmed.hopscreen.usb.UsbAccessoryConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class OpenFailureTest {

    @Test
    fun `a reconnect try with no accessory is one line with its number and the reason`() {
        val f = OpenFailure.of(2, IllegalArgumentException("no accessory attached"))
        assertEquals("reconnect try 2 failed: no accessory attached", f.line)
        assertTrue(f.notAttached)
        assertFalse(f.unexpected)
    }

    @Test
    fun `an accessory that Android does not return is one line, and not proof that the car is gone`() {
        val f = OpenFailure.of(1, null)
        assertEquals("reconnect try 1 failed: openAccessory() returned null", f.line)
        assertFalse(f.notAttached)
        assertFalse(f.unexpected)
    }

    @Test
    fun `any other error keeps its stack trace`() {
        listOf(SecurityException("made up"), IllegalArgumentException("made up")).forEach { e ->
            val f = OpenFailure.of(3, e)
            assertTrue(f.line, f.line.startsWith("reconnect try 3 failed: ${e.javaClass.name}: made up\n\tat "))
            assertTrue(f.unexpected)
            assertFalse(f.notAttached)
        }
    }

    @Test
    fun `a start that is no reconnect try says so`() {
        assertEquals("cable start failed: no accessory attached", OpenFailure.of(0, IllegalArgumentException("no accessory attached")).line)
    }

    @Test
    fun `the open call hands over Android's exception and returns null`() {
        val thrown = IllegalArgumentException("no accessory attached")
        val accessory = mock(UsbAccessory::class.java)
        val usb = mock(UsbManager::class.java)
        `when`(usb.openAccessory(accessory)).thenThrow(thrown)
        val context = mock(Context::class.java)
        `when`(context.getSystemService(Context.USB_SERVICE)).thenReturn(usb)
        var seen: Exception? = null
        assertNull(UsbAccessoryConnection.open(context, accessory) { seen = it })
        assertSame(thrown, seen)
    }
}
