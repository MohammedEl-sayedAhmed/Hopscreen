package io.github.mohammedelsayedahmed.hopscreen.voice

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.FakeSharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.MockedConstruction
import org.mockito.Mockito
import kotlin.io.path.createTempDirectory

/** [VoiceButton] on a made-up phone that keeps and drops the saved choice as Android does (#141, AgDR-0023). */
class VoiceButtonTest {
    private val phone = Phone()
    private val context = phone.context
    private val link = Any()
    private val mocked = mutableListOf<MockedConstruction<*>>()

    @Before
    fun start() {
        // The test's android.jar has no code in these two.
        mocked += Mockito.mockConstruction(Intent::class.java, Mockito.withSettings().defaultAnswer(Mockito.RETURNS_SELF))
        mocked += Mockito.mockConstruction(ComponentName::class.java)
        VoiceButton.processStarted(context)
    }

    @After
    fun end() {
        // VoiceButton is one object for the whole process.
        VoiceButton.linkEnded(context, link)
        VoiceButton.turn(context, false)
        mocked.forEach { it.close() }
    }

    private fun connected() = VoiceButton.connected(context, link) { true }

    /** As the setting's row does. */
    private fun turnOn(): VoiceSetup {
        VoiceButton.turn(context, true)
        return VoiceButton.look(context).first
    }

    private fun chooseHopscreen() {
        VoiceButton.setupIntent()
        phone.always(OWN)
        VoiceButton.hopscreenChosen()
    }

    @Test
    fun `the setting turned on during a drive keeps the app that the user saved`() {
        phone.others += listOf(GOOGLE, MAKER)
        phone.always(GOOGLE)
        connected()
        VoiceButton.turn(context, true)
        assertFalse("on before anyone asked who wins", phone.on)
        assertEquals(VoiceSetup.OTHER_APP, VoiceButton.look(context).first)
        assertEquals(GOOGLE, phone.press())
        VoiceButton.linkEnded(context, link)
        assertEquals(GOOGLE, phone.press())
    }

    @Test
    fun `the setting turned on during a drive answers after the choice`() {
        phone.others += GOOGLE
        connected()
        assertEquals(VoiceSetup.CHOOSE, turnOn())
        chooseHopscreen()
        assertEquals(VoiceSetup.READY, VoiceButton.look(context).first)
        VoiceButton.leftSetup(context)
        assertEquals(OWN, phone.press())
        VoiceButton.linkEnded(context, link)
        assertEquals(GOOGLE, phone.press())
    }

    @Test
    fun `a voice app installed after the setup asks for the choice again`() {
        phone.others += GOOGLE
        turnOn()
        chooseHopscreen()
        assertEquals(VoiceSetup.READY, VoiceButton.look(context).first)
        VoiceButton.leftSetup(context)
        phone.others += MAKER
        assertEquals(VoiceSetup.CHOOSE, VoiceButton.look(context).first)
        assertTrue(AppSettings.wheelVoiceButton(context))
    }

    @Test
    fun `a press before Android Auto takes keys loses only that press`() {
        phone.others += GOOGLE
        turnOn()
        chooseHopscreen()
        VoiceButton.look(context)
        val session = AaSessionProbe(context)
        session.onEstablished = ::connected
        connected()
        VoiceButton.pressedWithoutSession(context)
        assertEquals(GOOGLE, phone.press())
        session.inputChannelOpened()
        assertEquals(OWN, phone.press())
    }

    @Test
    fun `the log says if the Bluetooth app started the activity`() {
        assertEquals("yes", sender("com.android.bluetooth"))
        assertEquals("yes", sender("com.google.android.bluetooth"))
        assertEquals("yes", sender("maker.bluetooth", uid = 1002))
        assertEquals("yes, for the second user of the phone", "yes", sender("maker.bluetooth", uid = 1_001_002))
        assertEquals("no", sender("app.other", uid = 10_123))
        assertEquals("hidden by Android", "unknown", sender(null))
        assertEquals("no such app for us", "unknown", sender("app.hidden"))
    }

    @Test
    fun `a sender that names itself or sends a broken request is unknown`() {
        assertEquals("unknown", sender("com.android.bluetooth") { Mockito.`when`(it.hasExtra(Intent.EXTRA_REFERRER)).thenReturn(true) })
        assertEquals("unknown", sender("com.android.bluetooth") { Mockito.`when`(it.hasExtra(Intent.EXTRA_REFERRER_NAME)).thenReturn(true) })
        assertEquals("unknown", sender("com.android.bluetooth") { Mockito.`when`(it.hasExtra(Mockito.any())).thenThrow(IllegalStateException("broken")) })
    }

    /** Without a [uid], Android does not find the app. */
    private fun sender(name: String?, uid: Int? = null, request: (Intent) -> Unit = {}): String {
        val intent = Mockito.mock(Intent::class.java).also(request)
        val from = name?.let { host -> Mockito.mock(Uri::class.java).also { Mockito.`when`(it.host).thenReturn(host) } }
        val packages = Mockito.mock(PackageManager::class.java) { uid ?: throw PackageManager.NameNotFoundException() }
        val activity = Mockito.mock(Activity::class.java)
        Mockito.`when`(activity.intent).thenReturn(intent)
        Mockito.`when`(activity.referrer).thenReturn(from)
        Mockito.`when`(activity.packageManager).thenReturn(packages)
        return VoiceButton.fromBluetoothApp(activity)
    }

    /**
     * Android's answer to a voice request, after AOSP's `findPreferredActivity`: "Always" saves the app and the set of
     * apps at that time. With an app outside this set, the list shows, and a real press also drops the saved choice.
     * An app's own look drops nothing.
     */
    private class Phone {
        val others = mutableListOf<String>()
        var on = false
        private var saved: Pair<String, Set<String>>? = null

        private fun answering() = (if (on) listOf(OWN) else emptyList()) + others

        fun always(app: String) {
            saved = app to answering().toSet()
        }

        /** The app that opens. */
        fun press(): String? = resolve(real = true)

        private fun resolve(real: Boolean): String? {
            val now = answering()
            if (now.size < 2) return now.firstOrNull()
            val (app, set) = saved?.takeIf { it.first in now } ?: return LIST
            if (set.containsAll(now)) return app
            if (real) saved = null
            return LIST
        }

        private fun info(app: String) = Mockito.mock(ResolveInfo::class.java).apply {
            activityInfo = Mockito.mock(ActivityInfo::class.java).apply {
                packageName = app
                name = "Voice"
                exported = true
            }
        }

        private val packages = Mockito.mock(PackageManager::class.java) { call ->
            when (call.method.name) {
                "queryIntentActivities" -> answering().map(::info)
                "resolveActivity" -> resolve(real = false)?.let(::info)
                "getComponentEnabledSetting" ->
                    if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                "setComponentEnabledSetting" -> {
                    assertEquals(PackageManager.DONT_KILL_APP, call.getArgument(2))
                    on = call.getArgument<Int>(1) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    null
                }
                else -> error("not expected: ${call.method.name}")
            }
        }

        val context: Context = FakeSharedPreferences().context().also {
            Mockito.`when`(it.applicationContext).thenReturn(it)
            Mockito.`when`(it.getExternalFilesDir(null)).thenReturn(createTempDirectory().toFile())
            Mockito.`when`(it.packageName).thenReturn(OWN)
            Mockito.`when`(it.packageManager).thenReturn(packages)
        }
    }

    private companion object {
        const val OWN = "app.hopscreen"
        const val GOOGLE = "app.google"
        const val MAKER = "app.maker"
        const val LIST = "the app list"
    }
}
