package io.github.mohammedelsayedahmed.hopscreen

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe
import io.github.mohammedelsayedahmed.hopscreen.aa.AaTlsReceiver
import io.github.mohammedelsayedahmed.hopscreen.aa.AaVersionProbe
import io.github.mohammedelsayedahmed.hopscreen.carui.HomeWidget
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.AboutScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.AdvancedScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.CarHomeScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.CarPictureScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.CarWidgetScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.CarTestScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.DeveloperToolsScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.SoundMicScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.backTarget
import io.github.mohammedelsayedahmed.hopscreen.ui.HelpScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.HomeScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.NearbyCarsScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.SettingsScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.SetupScreen
import io.github.mohammedelsayedahmed.hopscreen.ui.UsageNotice
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.HopscreenTheme
import io.github.mohammedelsayedahmed.hopscreen.update.AppUpdates

enum class Screen { SETUP, HOME, SETTINGS, HELP, ABOUT, NEARBY, ADVANCED, CAR_PICTURE, SOUND_MIC, UPDATES, DEVELOPER, CAR_TEST, CAR_HOME, CAR_WIDGET }

/** The phone app: one Compose activity. The car's USB attach goes to [CableAttachActivity], which opens this one. */
class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app follows the phone's dark or light mode, and so do the system bar icons.
        enableEdgeToEdge(
            androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        Log.i(TAG, "onCreate: launch intent action=${intent?.action} extras=${intent?.extras}")
        io.github.mohammedelsayedahmed.hopscreen.diagnostics.CrashMarker.consumeLastCrash(this)?.let { summary ->
            Toast.makeText(this, "Restarted after a crash: $summary", Toast.LENGTH_LONG).show()
        }
        AppUpdates.checkIfDue(this)
        maybeStartAaTls(intent)
        val firstScreen = if (AppSettings.setupComplete(this)) Screen.HOME else Screen.SETUP
        setContent {
            HopscreenTheme {
                var screen by rememberSaveable { mutableStateOf(firstScreen) }
                var fromSettings by rememberSaveable { mutableStateOf(false) }
                var nearbyFrom by rememberSaveable { mutableStateOf(Screen.HOME) }
                val back = {
                    screen = backTarget(screen, fromSettings, nearbyFrom)
                    if (screen == Screen.HOME) fromSettings = false
                }
                val openNearby = { from: Screen -> nearbyFrom = from; screen = Screen.NEARBY }
                LaunchedEffect(screen) { io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.screen(screen.name.lowercase()) }
                BackHandler(enabled = screen != Screen.HOME && screen != Screen.SETUP) {
                    io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog.tap("back", "from=${screen.name.lowercase()}")
                    back()
                }
                when (screen) {
                    Screen.SETUP -> SetupScreen(onDone = { screen = Screen.HOME }, onOpenNearby = { openNearby(Screen.SETUP) })
                    Screen.HOME -> HomeScreen(
                        onOpenSettings = { screen = Screen.SETTINGS },
                        onOpenNearby = { openNearby(Screen.HOME) },
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        onBack = back,
                        onHelp = { fromSettings = true; screen = Screen.HELP },
                        onAbout = { fromSettings = true; screen = Screen.ABOUT },
                        onAdvanced = { screen = Screen.ADVANCED },
                        onCarHome = { screen = Screen.CAR_HOME },
                    )
                    Screen.ADVANCED -> AdvancedScreen(
                        onBack = back,
                        onCarPicture = { screen = Screen.CAR_PICTURE },
                        onSound = { screen = Screen.SOUND_MIC },
                        onUpdates = { screen = Screen.UPDATES },
                        onDeveloper = { screen = Screen.DEVELOPER },
                    )
                    Screen.CAR_PICTURE -> CarPictureScreen(onBack = back)
                    Screen.SOUND_MIC -> SoundMicScreen(onBack = back)
                    Screen.UPDATES -> AppUpdates.UpdatesScreen(onBack = back)
                    Screen.DEVELOPER -> DeveloperToolsScreen(onBack = back, onCarTest = { screen = Screen.CAR_TEST })
                    Screen.CAR_TEST -> CarTestScreen(onBack = back)
                    Screen.CAR_HOME -> CarHomeScreen(onBack = back, onWidget = { screen = Screen.CAR_WIDGET })
                    Screen.CAR_WIDGET -> CarWidgetScreen(onBack = back)
                    Screen.HELP -> HelpScreen(onBack = back, onRunSetup = { fromSettings = false; screen = Screen.SETUP })
                    Screen.ABOUT -> AboutScreen(onBack = back)
                    Screen.NEARBY -> NearbyCarsScreen(onBack = back, onConnecting = { screen = Screen.HOME })
                }
                // The first-start notice of the usage counts, over any screen, never during a car session (#166).
                UsageNotice()
            }
        }
    }

    /**
     * Debug-build-only headless entry point for the AA TLS receiver, so it can
     * be driven over adb rather than by tapping Developer Tools:
     *
     *   adb shell am start -n io.github.mohammedelsayedahmed.hopscreen/io.github.mohammedelsayedahmed.hopscreen.MainActivity --es aa_tls start \
     *       [--es aa_mode dial|listen] [--es aa_role server|client|auto] \
     *       [--ei aa_port 5277] [--es aa_host 127.0.0.1]
     *
     *   adb shell am start -n io.github.mohammedelsayedahmed.hopscreen/io.github.mohammedelsayedahmed.hopscreen.MainActivity --es aa_tls stop
     *
     * Refuses to do anything outside a debuggable build, so a release APK
     * can't be poked into opening a listener from the shell.
     */
    private fun maybeStartAaTls(intent: Intent?) {
        val probe = intent?.getStringExtra("aa_probe")
        if (probe != null) {
            if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                when (probe) {
                    "stop" -> { AaVersionProbe.active?.stop(); AaSessionProbe.active?.stop() }
                    "session" -> if (AaSessionProbe.active == null) {
                        val cfg = AaSessionProbe.Config(
                            versionMajor = intent.getIntExtra("aa_vmajor", -1).takeIf { it >= 0 },
                            versionMinor = intent.getIntExtra("aa_vminor", -1).takeIf { it >= 0 },
                        )
                        AaSessionProbe(this, cfg).start()
                    }
                    else -> if (AaVersionProbe.active == null) AaVersionProbe(this).start()
                }
            }
            return
        }

        val op = intent?.getStringExtra("aa_tls") ?: return
        val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debuggable) {
            Log.w(TAG, "aa_tls='$op' ignored: not a debuggable build")
            return
        }

        if (op == "stop") {
            Log.i(TAG, "aa_tls: stopping receiver")
            AaTlsReceiver.active?.stop()
            Toast.makeText(this, R.string.dev_tls_stopped, Toast.LENGTH_SHORT).show()
            return
        }

        if (AaTlsReceiver.active != null) {
            Log.w(TAG, "aa_tls: receiver already running, ignoring '$op'")
            Toast.makeText(this, R.string.dev_tls_running, Toast.LENGTH_SHORT).show()
            return
        }

        val mode = when (intent.getStringExtra("aa_mode")?.lowercase()) {
            "listen" -> AaTlsReceiver.Mode.LISTEN
            else -> AaTlsReceiver.Mode.DIAL
        }
        val role = when (intent.getStringExtra("aa_role")?.lowercase()) {
            "server" -> AaTlsReceiver.TlsRole.SERVER
            "client" -> AaTlsReceiver.TlsRole.CLIENT
            else -> AaTlsReceiver.TlsRole.AUTO
        }
        val config = AaTlsReceiver.Config(
            mode = mode,
            host = intent.getStringExtra("aa_host") ?: "127.0.0.1",
            port = intent.getIntExtra("aa_port", 5277),
            tlsRole = role,
        )
        Log.i(TAG, "aa_tls: starting receiver $config")
        AaTlsReceiver(this, config).start()
        Toast.makeText(this, getString(R.string.dev_tls_started, mode.name, role.name), Toast.LENGTH_SHORT).show()
    }

    override fun onStart() {
        super.onStart()
        // Opening the app connects to the remembered car; the cable and a running attempt both win.
        // Without Nearby devices the scan can only fail; Home's Connect without a cable asks for it instead.
        val canScan = checkSelfPermission(io.github.mohammedelsayedahmed.hopscreen.ui.NEARBY_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (canScan && io.github.mohammedelsayedahmed.hopscreen.ui.shouldAutoConnect(io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder.snapshot, AppSettings.wirelessCar(this) != null)) {
            io.github.mohammedelsayedahmed.hopscreen.ui.startWireless(this)
        }
    }

    /** The driver left the setup page of a widget that they chose for the car's Home (#262). Every other answer has its own launcher. */
    @Deprecated("The widget host can only start a setup page this way.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == HomeWidget.SETUP_REQUEST) HomeWidget.setupEnded(this, finished = resultCode == RESULT_OK)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Log.i(TAG, "onNewIntent: action=${intent.action}")
        maybeStartAaTls(intent)
    }

}
