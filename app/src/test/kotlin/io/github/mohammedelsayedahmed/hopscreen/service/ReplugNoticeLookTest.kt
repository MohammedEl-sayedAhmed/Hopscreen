package io.github.mohammedelsayedahmed.hopscreen.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.MockedConstruction
import org.mockito.MockedStatic
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.Mockito.withSettings
import java.io.File

/**
 * How the re-plug notice looks (#218): it pops up with a sound, and a locked phone shows its full text. The
 * notification of the running car connection stays quiet. The service's own code runs here, on made-up Android
 * classes. [ReplugNoticeTest] has the rule for when the notice shows.
 */
class ReplugNoticeLookTest {
    private val manager = mock(NotificationManager::class.java)
    private val service = mock(UsbLinkForegroundService::class.java)
    private val closeables = mutableListOf<AutoCloseable>()

    /** The arguments of each channel and each notification builder that the code makes. */
    private val channels = mutableListOf<List<Any?>>()
    private val builderChannels = mutableListOf<Any?>()
    private lateinit var builders: MockedConstruction<NotificationCompat.Builder>

    @Before
    fun setUp() {
        `when`(service.getSystemService(NotificationManager::class.java)).thenReturn(manager)
        `when`(service.getString(anyInt())).thenReturn("text")
        UsbLinkForegroundService::class.java.getDeclaredField("serviceLog\$delegate").apply { isAccessible = true }
            .set(service, lazyOf(mock(DiagnosticLogger::class.java)))

        val phone = mock(NotificationManagerCompat::class.java)
        `when`(phone.areNotificationsEnabled()).thenReturn(true)
        val compat: MockedStatic<NotificationManagerCompat> = mockStatic(NotificationManagerCompat::class.java)
        compat.`when`<NotificationManagerCompat> { NotificationManagerCompat.from(any()) }.thenReturn(phone)
        builders = mockConstruction(NotificationCompat.Builder::class.java, withSettings().defaultAnswer(RETURNS_SELF)) { builder, context ->
            builderChannels += context.arguments()[1]
            `when`(builder.build()).thenReturn(mock(Notification::class.java))
        }
        closeables += listOf(
            compat,
            builders,
            mockStatic(PendingIntent::class.java),
            mockConstruction(Intent::class.java),
            mockConstruction(NotificationChannel::class.java) { _, context -> channels += context.arguments().toList() },
        )
    }

    @After
    fun tearDown() = closeables.forEach { it.close() }

    private fun call(name: String, type: Class<*>, argument: Any) {
        UsbLinkForegroundService::class.java.getDeclaredMethod(name, type).apply { isAccessible = true }.invoke(service, argument)
    }

    @Test
    fun `the notice uses the channel that pops up with a sound`() {
        call("notifyReplug", String::class.java, "watchdog")

        assertEquals(listOf<Any?>("aa_needs_tap"), builderChannels)
        assertEquals(listOf("aa_needs_tap" to NotificationManager.IMPORTANCE_HIGH), channels.map { it[0] to it[2] })
        // Android drops a notification whose channel does not exist yet.
        inOrder(manager).apply {
            verify(manager).createNotificationChannel(any())
            verify(manager).notify(eq(5), any())
        }
    }

    @Test
    fun `another notice of the app does not silence it`() {
        call("notifyReplug", String::class.java, "watchdog")

        // With no group, Android 16 adds it to the group of the app's other notices, with no sound and no pop-up.
        verify(builders.constructed().single()).setGroup("replug")
    }

    @Test
    fun `a locked phone shows the full text of the notice`() {
        call("notifyReplug", String::class.java, "watchdog")

        verify(builders.constructed().single()).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
    }

    @Test
    fun `nothing takes the room of the title`() {
        call("notifyReplug", String::class.java, "watchdog")

        verify(builders.constructed().single(), never()).setSubText(any())
    }

    @Test
    fun `the notification of the running connection stays on the quiet channel`() {
        call("buildNotification", ConnectionSnapshot::class.java, ConnectionSnapshot())

        assertEquals(listOf<Any?>("usb_link"), builderChannels)
        verify(manager, never()).createNotificationChannel(any())
    }

    @Test
    fun `each channel is made in one place, and the connection's channel is quiet`() {
        val made = Regex("""\bNotificationChannel\(.*?(IMPORTANCE_\w+)""", RegexOption.DOT_MATCHES_ALL)
        val found = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> made.findAll(file.readText()).map { "${file.name} ${it.groupValues[1]}" } }.toList()
        assertEquals(listOf("AndroidAutoServer.kt IMPORTANCE_HIGH", "UsbLinkForegroundService.kt IMPORTANCE_LOW"), found.sorted())
    }
}
