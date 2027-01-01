package io.github.mohammedelsayedahmed.hopscreen.service

import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import io.github.mohammedelsayedahmed.hopscreen.link.CarSession
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.mohammedelsayedahmed.hopscreen.HopscreenApplication
import io.github.mohammedelsayedahmed.hopscreen.MainActivity
import io.github.mohammedelsayedahmed.hopscreen.aa.AndroidAutoServer
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.AdbHandshakeProbe
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.link.QdTransport
import io.github.mohammedelsayedahmed.hopscreen.link.SocketTransport
import io.github.mohammedelsayedahmed.hopscreen.voice.MicAnswer
import io.github.mohammedelsayedahmed.hopscreen.voice.VoiceDecisions
import io.github.mohammedelsayedahmed.hopscreen.voice.VoiceMic
import io.github.mohammedelsayedahmed.hopscreen.wireless.CarHello
import io.github.mohammedelsayedahmed.hopscreen.wireless.CarMatch
import io.github.mohammedelsayedahmed.hopscreen.wireless.NearbyDevice
import io.github.mohammedelsayedahmed.hopscreen.wireless.RememberedCar
import io.github.mohammedelsayedahmed.hopscreen.wireless.WirelessLink
import io.github.mohammedelsayedahmed.hopscreen.wireless.findCar
import java.net.InetAddress
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.UsbSnifferDiagnostic

/**
 * Keeps the USB link alive while the app is backgrounded (screen off is
 * expected and fine — see claude/roadmap.md; this does NOT force the screen
 * on, only holds a partial wake lock so the CPU doesn't doze mid-read).
 * Currently only drives [UsbSnifferDiagnostic]; swap in the real protocol
 * once Phase 3 lands.
 */
class UsbLinkForegroundService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var sniffer: UsbSnifferDiagnostic? = null
    private var adbProbe: AdbHandshakeProbe? = null
    private var session: CarSession? = null
    private var pendingAccessory: UsbAccessory? = null
    private var resumeActiveMode: ((UsbAccessory) -> Unit)? = null
    private var detachStopRunnable: Runnable? = null
    // Confirmed from real logs (chatgpt-status.md "EIO" findings): the
    // Mirror transport dies with "read failed: EIO" after sustained use,
    // at a different request count every time -- not a fixed timeout or
    // counter, looks like CarbitLink itself dropping the link. Previously
    // this always fell straight to stopSelfCleanly(), which is the actual
    // mechanism behind the long-standing "have to manually toggle head
    // unit server" complaint. The accessory is usually still physically
    // attached when this happens (unlike a real unplug, which the
    // detachReceiver below already handles separately with its own grace
    // period) -- reusing the already-granted [pendingAccessory] avoids
    // re-triggering Android's accessory chooser (see maybeScheduleReconnect's
    // comment for why a *fresh* openAccessory() retry loop was avoided
    // before). Capped and backed off so a permanently-dead link still gives
    // up instead of retrying forever.
    private var transportReconnectAttempts = 0
    private var transportReconnectRunnable: Runnable? = null
    /** The last cable start found no accessory attached: the car is off or unplugged. */
    private var accessoryGone = false
    private var stopping = false

    private val wirelessLog by lazy { DiagnosticLogger(this, "wireless") }
    private val phoneLog by lazy { DiagnosticLogger(this, "phone") }
    private val serviceLog by lazy { DiagnosticLogger(this, "service") }

    // Asks for a new plug-in when the car stopped serving a cable start that came late (#158), or stops the music (#233).
    private val replugNotice = ReplugNotice(show = ::notifyReplug, showMusic = ::notifyMusicStopped, takeAway = ::cancelReplug)
    private var wirelessLink: WirelessLink? = null
    private var wirelessTarget: RememberedCar? = null
    private var connectingTo: String? = null
    private var carHost: Pair<String, InetAddress?>? = null
    private var wirelessStreamed = false
    private var wirelessTimeout: Runnable? = null
    private var reconnectUntil = 0L

    private val stateListener: (ConnectionSnapshot) -> Unit = {
        updateNotification(it)
        if (it.carShowsPicture) handler.post { replugNotice.carShowsPicture() }
        // A reconnect that streams again refills the budget; a dead link never streams, so it still gives up.
        if (it.phase == ConnectionPhase.STREAMING && it.link == CarLink.WIRELESS && it.wireless != WirelessPhase.IDLE) {
            handler.post { onWirelessStreaming() }
        }
        if (it.phase == ConnectionPhase.STREAMING) {
            handler.post { transportReconnectAttempts = 0 }
            AppSettings.setCarConnectedOnce(this)
        }
    }

    // Shouldn't keep running (and showing a notification) indefinitely once
    // actually unplugged from the car -- 30s grace in case it's a brief
    // reseat, then quietly stop: no lingering service, no lingering AA
    // reconnect loop, notification gone.
    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.i(TAG, "USB_ACCESSORY_DETACHED -- stopping in 30s unless reattached")
            // The driver pulled the cable, as the re-plug notice asks.
            replugNotice.plugInOver()
            detachStopRunnable?.let { handler.removeCallbacks(it) }
            val runnable = Runnable {
                Log.i(TAG, "detachStopRunnable: still unplugged after 30s, stopping")
                stopping = true
                stopSelfCleanly()
            }
            detachStopRunnable = runnable
            handler.postDelayed(runnable, 30_000L)
        }
    }

    // Testers report car blackouts on screen lock; this puts the lock next to them in the log.
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            phoneLog.log(intent.action.orEmpty().substringAfterLast('.'))
            // An app screen can resume behind the lock screen; the unlock is then the moment it is really in front.
            if (intent.action == Intent.ACTION_USER_PRESENT) maybeAddMicType()
        }
    }

    // A start on a locked phone gets no microphone type; ask once more when the user has an app screen in front.
    private val micRetry = MicTypeRetry()
    private val frontListener: () -> Unit = { maybeAddMicType() }
    /** True once this service asked for the microphone type with an app screen in front, so it also gets sound (Android 11 to 13). */
    private var micAskedInFront = false

    override fun onCreate() {
        super.onCreate()
        running = this
        createNotificationChannel()
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        HopscreenApplication.addFrontListener(frontListener)
        ConnectionStateHolder.addListener(stateListener)
        val filter = IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(detachReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(detachReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand: action=${intent?.action}")
        when (intent?.action) {
            ACTION_START_SNIFFER -> handleStart(intent) { accessory -> beginSniffing(accessory) }
            ACTION_START_ADB_PROBE -> handleStart(intent) { accessory -> beginAdbProbe(accessory) }
            ACTION_START_SESSION -> {
                // A replug while this service still holds a cable is the same drive, not a fresh connection.
                val fresh = pendingAccessory == null
                noteCableStart(intent)
                handleStart(intent) { accessory -> beginSession(accessory, fresh) }
            }
            ACTION_START_WIRELESS -> {
                val address = intent.getStringExtra(EXTRA_CAR_ADDRESS)
                val target = address?.let { RememberedCar(intent.getStringExtra(EXTRA_CAR_NAME) ?: it, it) }
                    ?: AppSettings.wirelessCar(this)
                beginWireless(target)
            }
            ACTION_ADD_MICROPHONE -> addMicForVoice(startId)
            ACTION_STOP -> {
                Log.i(TAG, "onStartCommand: ACTION_STOP")
                // Before cleanUp ends the link, so the usage counts see a stop by the user, not a link failure.
                io.github.mohammedelsayedahmed.hopscreen.usage.Usage.linkStopped()
                stopping = true
                stopSelfCleanly()
            }
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent, begin: (UsbAccessory) -> Unit) {
        val accessory = intent.getParcelableExtra<UsbAccessory>(UsbManager.EXTRA_ACCESSORY)
        if (accessory == null) {
            Log.w(TAG, "handleStart: ${intent.action} with no EXTRA_ACCESSORY")
            return
        }
        Log.i(TAG, "handleStart: ${intent.action} with accessory=${accessory.manufacturer}/${accessory.model}")
        pendingAccessory = accessory
        // The cable wins: drop any wireless search before the cable session starts.
        closeWireless(disconnect = true)
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        // A fresh connect request from outside (user action, accessory
        // attach) -- not an internal transport-failure retry -- so the
        // backoff/stop state from any earlier reconnect attempt no longer
        // applies.
        transportReconnectRunnable?.let { handler.removeCallbacks(it) }
        transportReconnectRunnable = null
        transportReconnectAttempts = 0
        stopping = false
        // CRASH SEEN ON REAL HARDWARE (claude/roadmap.md): starting a
        // connectedDevice-typed foreground service throws SecurityException
        // once the accessory's permission grant has lapsed (e.g. it was
        // unplugged between the intent being sent and this running). Don't
        // let that take the whole app down.
        val started = try {
            startForegroundWithMic()
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "startForeground(connectedDevice) refused -- accessory permission likely lapsed", e)
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = "No USB accessory permission") }
            stopSelf()
            false
        }
        if (started) {
            acquireWakeLock()
            begin(accessory)
        }
    }

    private fun beginSniffing(accessory: UsbAccessory) {
        Log.i(TAG, "beginSniffing: ${accessory.manufacturer}/${accessory.model}")
        adbProbe?.stop()
        sniffer?.stop()
        val s = UsbSnifferDiagnostic(this)
        sniffer = s
        resumeActiveMode = ::beginSniffing
        s.start(accessory)
    }

    private fun beginAdbProbe(accessory: UsbAccessory) {
        Log.i(TAG, "beginAdbProbe: ${accessory.manufacturer}/${accessory.model}")
        sniffer?.stop()
        adbProbe?.stop()
        val p = AdbHandshakeProbe(this)
        adbProbe = p
        resumeActiveMode = ::beginAdbProbe
        p.start(accessory)
    }

    private fun beginSession(accessory: UsbAccessory, fresh: Boolean = false) {
        // Stop a wireless session while link is still WIRELESS, so its ERROR can't stop the service.
        // It keeps Android Auto running, and the cable session attaches to it (openAndroidAuto).
        if (ConnectionStateHolder.snapshot.link == CarLink.WIRELESS) {
            session?.stop()
            session = null
        }
        ConnectionStateHolder.update { it.copy(link = CarLink.CABLE, wireless = WirelessPhase.IDLE, suggestion = null) }
        Log.i(TAG, "beginSession: ${accessory.manufacturer}/${accessory.model}")
        sniffer?.stop()
        adbProbe?.stop()
        session?.stop()
        lateinit var s: CarSession
        s = CarSession(this, accessory, onMusicStopped = { if (session === s) replugNotice.musicStopped() }) { reason ->
            handler.post {
                Log.i(TAG, "session ended: $reason")
                // A replaced session's end must not stop the service under the new one.
                if (session !== s) return@post
                session = null
                if (!stopping) replugNotice.sessionEnded(reason)
                if (!stopping && isTransportIoFailure(reason) && pendingAccessory != null) {
                    scheduleTransportReconnect()
                } else {
                    stopSelfCleanly()
                }
            }
        }
        session = s
        val started = s.start(transportReconnectAttempts)
        accessoryGone = s.openFailure?.notAttached == true
        if (!started) {
            ConnectionStateHolder.update { it.copy(phase = ConnectionPhase.ERROR, lastError = s.openFailure?.reason) }
            session = null
            // openAccessory() can fail this way for a beat right after a
            // physical USB-C reconnect (uevent port0-partner "add" lands a
            // few hundred ms before the accessory is actually openable) --
            // confirmed live: a reconnect attempt landed here mid-retry
            // sequence and this unconditionally called stopSelfCleanly(),
            // throwing away the remaining retry budget even though the
            // accessory physically came back ~4s later. Route through the
            // same retry path as a transport read/write failure instead of
            // giving up on the first miss.
            if (!stopping && pendingAccessory != null) {
                scheduleTransportReconnect()
            } else {
                stopSelfCleanly()
            }
            return
        }
    }

    override fun onDestroy() {
        if (running === this) running = null
        closeWireless(disconnect = true)
        session?.stop()
        session = null
        ConnectionStateHolder.removeListener(stateListener)
        HopscreenApplication.removeFrontListener(frontListener)
        micRetry.clear()
        detachStopRunnable?.let { handler.removeCallbacks(it) }
        detachStopRunnable = null
        runCatching { unregisterReceiver(detachReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        sniffer?.stop()
        adbProbe?.stop()
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Called by the sniffer/transport layer (via ConnectionStateHolder) on
     * link loss. No auto-retry here (holding/retrying the accessory blocked
     * Android's app chooser on the next plug-in) -- just release everything;
     * [detachReceiver] handles the real "give it 30s in case it's a brief
     * reseat" grace period off the actual USB detach event instead.
     */
    // An ERROR left by the last service instance isn't news. Treating it as new stopped a replugged cable's session.
    private var lastPhase: ConnectionPhase? = ConnectionStateHolder.snapshot.phase

    private fun maybeScheduleReconnect(snapshot: ConnectionSnapshot) {
        val previous = lastPhase
        lastPhase = snapshot.phase
        // Wireless runs its own reconnect window; see onWirelessSessionEnded.
        if (!shouldStopOnError(previous, snapshot)) return
        // A cable session's end callback reopens or stops; stopping here left its reopen running unprotected.
        if (session != null) return
        stopSelfCleanly()
    }

    /**
     * Android 14 refuses a microphone-typed start from the background (transport reconnects run there),
     * so fall back to connectedDevice alone rather than failing the session. [maybeAddMicType] asks again later.
     *
     * A driver who uses "Send location to the car" or "New car screen" also gets the location type, in the same
     * call: without it, a locked phone gives the service no location (#267, AgDR-0035) and the new screen no speed
     * (#261). [LinkServiceTypes] has the calls and their order. For every other driver they are the calls of before.
     */
    private fun startForegroundWithMic(wireless: Boolean = false) {
        val notification = buildNotification(ConnectionStateHolder.snapshot)
        val micGranted = micGranted()
        val locationWanted = wantsLocation()
        val plan = LinkServiceTypes.plan(
            LinkServiceTypes.Ask(
                Build.VERSION.SDK_INT, micGranted,
                // Wi-Fi Direct scans count as location access up to Android 12, so a reconnect mid-drive needs this type.
                wifiDirectLocation = wireless && needsLocationForWifiDirect() && hasFineLocation(),
                readsLocation = locationWanted,
            ),
        )
        // The log lines of before, with their texts and their order: people read them in the logs of old drives.
        val last = plan.steps.last()
        val withoutMic = "service started without microphone (permission=$micGranted)"
        val taken = LinkServiceTypes.start(
            plan,
            onRefused = { types, e ->
                val next = if (types and plan.added != 0) "retrying without the location type" else "retrying connectedDevice only"
                Log.w(TAG, "startForeground with ${LinkServiceTypes.names(types and last.inv())} refused -- $next", e)
            },
        ) { types ->
            if (types == last) phoneLog.log(withoutMic)
            startForeground(NOTIFICATION_ID, notification, types)
        }
        val mic = taken.types and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0
        if (mic) phoneLog.log("service started with microphone") else if (taken.types != last) phoneLog.log(withoutMic)
        // Only for a driver who needs the location: a log must show why a car got none, or showed no speed.
        if (plan.added != 0) phoneLog.log("location type: ${if (taken.types and plan.added != 0) "taken" else "refused"}")
        if (mic && appOnTop()) micAskedInFront = true
        if (taken.refused) {
            micRetry.refusedAtStart()
            // An app screen that came to the front during this start sends no new event.
            handler.post { maybeAddMicType() }
        } else if (mic) {
            micRetry.took(taken.types, locationWanted)
        }
    }

    /**
     * Adds the microphone type to a running service that was refused it at start, once, when an app
     * screen is in front: on an unlocked phone, or over the lock screen. A second startForeground() call
     * may add types (developer.android.com, "Launch a foreground service"). The call waits for an app
     * screen in front, because a refused call may take the service out of the foreground.
     *
     * For a driver whose service needs the location, the same call adds the location type too ([MicTypeRetry.plan]).
     */
    private fun maybeAddMicType() {
        // The microphone type only exists from Android 11.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val keyguardLocked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: true
        val state = MicTypeRetry.State(Build.VERSION.SDK_INT, micGranted(), foregroundServiceType,
            HopscreenApplication.inFront, keyguardLocked, appOnTop(), locationWanted = wantsLocation())
        if (!micRetry.take(state)) return
        val missing = LinkServiceTypes.names(MicTypeRetry.missing(state))
        try {
            val notification = buildNotification(ConnectionStateHolder.snapshot)
            val taken = LinkServiceTypes.start(
                MicTypeRetry.plan(state),
                onRefused = { _, e -> phoneLog.log("location type refused again: ${e.message}") },
            ) { types -> startForeground(NOTIFICATION_ID, notification, types) }
            val added = taken.types and state.currentTypes.inv()
            if (added != 0) phoneLog.log("${LinkServiceTypes.names(added)} type added after the app came to the front (locked=$keyguardLocked)")
        } catch (e: SecurityException) {
            phoneLog.log("$missing type refused again: ${e.message}")
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException (Android 12 and later) is an IllegalStateException.
            phoneLog.log("$missing type refused again: ${e.message}")
        }
    }

    /**
     * The voice button on a service that has no microphone ([addMicrophone]). It has its own path next to
     * [maybeAddMicType], which asks one time only for each refused start. It never puts a stopped service back.
     *
     * For a driver who sends the location to the car, it asks for the location type too ([MicTypeRetry.voicePlan]).
     * Its answer is about the microphone only.
     */
    private fun addMicForVoice(startId: Int) {
        val forCar = holdsCarLinkType()
        val answer = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !forCar -> MicAnswer.REFUSED
            !appOnTop() -> MicAnswer.NOT_ON_TOP
            else -> try {
                val notification = buildNotification(ConnectionStateHolder.snapshot)
                val locationWanted = wantsLocation()
                val plan = MicTypeRetry.voicePlan(foregroundServiceType, locationWanted)
                val taken = LinkServiceTypes.start(
                    plan,
                    onRefused = { _, e -> phoneLog.log("location type refused for the voice button: ${e.message}") },
                ) { types -> startForeground(NOTIFICATION_ID, notification, types) }
                micAskedInFront = true
                micRetry.took(taken.types, locationWanted)
                phoneLog.log("microphone type added for the voice button")
                if (taken.types and plan.added != 0) phoneLog.log("location type added for the voice button")
                MicAnswer.ADDED
            } catch (e: SecurityException) {
                phoneLog.log("microphone type refused for the voice button: ${e.message}")
                MicAnswer.REFUSED
            } catch (e: IllegalStateException) {
                phoneLog.log("microphone type refused for the voice button: ${e.message}")
                MicAnswer.REFUSED
            }
        }
        val onAnswer = micAnswer
        micAnswer = null
        onAnswer?.invoke(answer)
        if (!forCar) stopSelf(startId)
    }

    private fun holdsCarLinkType() = foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE != 0

    private fun micGranted() =
        checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun needsLocationForWifiDirect() = Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2

    private fun hasFineLocation() =
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** True for a driver whose service needs the location behind the lock screen: it is allowed, and one of the two settings is on. */
    private fun wantsLocation() = LinkServiceTypes.wantsLocation(
        precise = hasFineLocation(),
        rough = checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED,
        sendToCar = AppSettings.sendLocationToCar(this),
        newCarScreen = AppSettings.newCarScreen(this),
    )

    // --- wireless ---

    private fun beginWireless(target: RememberedCar?) {
        // startForegroundService needs startForeground even when there turns out to be nothing to do.
        startForegroundWithMic(wireless = true)
        if (target == null || ConnectionStateHolder.snapshot.link == CarLink.CABLE) {
            wirelessLog.log("start wireless ignored: ${if (target == null) "no car" else "cable session active"}")
            if (session == null) stopSelfCleanly()
            return
        }
        wirelessLog.log("start wireless: looking for '${target.name}' ${target.address}")
        stopping = false
        acquireWakeLock()
        closeWireless(disconnect = false)
        wirelessTarget = target
        wirelessStreamed = false
        ConnectionStateHolder.update {
            // A new search must not show the name of the car from the last link.
            it.copy(link = CarLink.WIRELESS, wireless = WirelessPhase.SEARCHING, suggestion = null,
                phase = ConnectionPhase.DISCONNECTED, target = target, carName = null, carIdentity = null)
        }
        startWirelessSession(fresh = true)
        wirelessLink = WirelessLink(this, wirelessLog, wirelessListener).also { it.scan() }
        armWirelessTimeout(SEARCH_TIMEOUT_MS) { endWireless(WirelessPhase.NOT_FOUND) }
    }

    private fun startWirelessSession(fresh: Boolean = false) {
        session?.stop()
        session = null
        lateinit var s: CarSession
        s = CarSession(this, null, keepAndroidAuto = true) { reason -> handler.post { if (session === s) onWirelessSessionEnded(reason) } }
        session = s
        s.startWireless()
    }

    private val wirelessListener = object : WirelessLink.Listener {
        override fun onPeers(peers: List<NearbyDevice>) {
            val target = wirelessTarget ?: return
            if (connectingTo != null || carHost != null) return
            when (val match = findCar(peers, target)) {
                is CarMatch.Found -> {
                    connectingTo = match.device.address
                    val found = target.copy(name = match.device.name)
                    wirelessTarget = found
                    val reconnecting = reconnectUntil > 0
                    ConnectionStateHolder.update {
                        it.copy(wireless = if (reconnecting) WirelessPhase.RECONNECTING else WirelessPhase.CONNECTING, suggestion = null, target = found)
                    }
                    wirelessLink?.connect(match.device.address)
                    if (!reconnecting) armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
                }
                is CarMatch.SameName -> ConnectionStateHolder.update { it.copy(suggestion = match.device) }
                CarMatch.None -> {}
            }
        }

        override fun onCarReachable(host: String, local: InetAddress?) {
            carHost = host to local
            if (ConnectionStateHolder.snapshot.wireless == WirelessPhase.SEARCHING) {
                ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.CONNECTING) }
                armWirelessTimeout(CONNECT_TIMEOUT_MS) { onAttemptFailed() }
            }
            sendHello(host, local)
        }

        override fun onGroupLost() {
            carHost = null
            connectingTo = null
            if (stopping || wirelessTarget == null) return
            if (!wirelessStreamed) {
                wirelessLink?.scan()
                return
            }
            if (needsLocationForWifiDirect() && !hasFineLocation()) {
                notifyOpenToReconnect()
                endWireless(WirelessPhase.IDLE)
                return
            }
            wirelessLog.log("link lost -- reconnecting for up to ${RECONNECT_WINDOW_MS / 1000}s")
            reconnectUntil = android.os.SystemClock.elapsedRealtime() + RECONNECT_WINDOW_MS
            ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.RECONNECTING) }
            startWirelessSession()
            wirelessLink?.scan()
            armWirelessTimeout(RECONNECT_WINDOW_MS) { endWireless(WirelessPhase.IDLE) }
        }

        override fun onWifiOff() = endWireless(WirelessPhase.WIFI_OFF)
    }

    /** Our own name first; CarbitLink's only if the car hasn't connected back within 3 s. */
    private fun sendHello(host: String, local: InetAddress?) {
        Thread({
            val before = SocketTransport.accepted
            for ((label, pkg) in listOf("own" to packageName, "carbitlink" to CarHello.CARBITLINK_PACKAGE)) {
                val answered = CarHello.send(host, local, pkg)
                val until = android.os.SystemClock.elapsedRealtime() + HELLO_WAIT_MS
                while (SocketTransport.accepted == before && android.os.SystemClock.elapsedRealtime() < until) Thread.sleep(100)
                if (SocketTransport.accepted > before) {
                    wirelessLog.log("hello answered: $label (reply=$answered)")
                    return@Thread
                }
                wirelessLog.log("hello as $label: no connect-back (reply=$answered)")
            }
            handler.post { if (carHost?.first == host) onAttemptFailed() }
        }, "car-hello").start()
    }

    /** Gives up, or inside the reconnect window drops the attempt and scans again. */
    private fun onAttemptFailed() {
        val phase = afterFailedAttempt(reconnectUntil, android.os.SystemClock.elapsedRealtime())
        if (phase != null) {
            endWireless(phase)
            return
        }
        wirelessLog.log("attempt failed -- scanning again inside the reconnect window")
        connectingTo = null
        carHost = null
        wirelessLink?.disconnect()
        wirelessLink?.scan()
    }

    private fun onWirelessStreaming() {
        val target = wirelessTarget ?: return
        cancelWirelessTimeout()
        reconnectUntil = 0L
        wirelessStreamed = true
        AppSettings.setWirelessCar(this, target)
        ConnectionStateHolder.update { it.copy(wireless = WirelessPhase.IDLE, suggestion = null) }
        wirelessLog.log("streaming to '${target.name}' -- remembered")
    }

    /** The car closed its connections; a group that is still up gets a fresh session and one more hello. */
    private fun onWirelessSessionEnded(reason: String) {
        session = null
        if (stopping || wirelessLink == null) return
        wirelessLog.log("wireless session ended: $reason")
        val host = carHost ?: return
        startWirelessSession()
        sendHello(host.first, host.second)
    }

    private fun endWireless(phase: WirelessPhase) {
        wirelessLog.log("wireless ended: $phase")
        ConnectionStateHolder.update { it.copy(wireless = phase) }
        stopping = true
        stopSelfCleanly()
    }

    private fun closeWireless(disconnect: Boolean) {
        cancelWirelessTimeout()
        wirelessLink?.let {
            if (disconnect) it.disconnect()
            it.close()
        }
        wirelessLink = null
        wirelessTarget = null
        connectingTo = null
        carHost = null
        reconnectUntil = 0L
    }

    private fun armWirelessTimeout(ms: Long, onTimeout: () -> Unit) {
        cancelWirelessTimeout()
        val r = Runnable { wirelessTimeout = null; onTimeout() }
        wirelessTimeout = r
        handler.postDelayed(r, ms)
    }

    private fun cancelWirelessTimeout() {
        wirelessTimeout?.let { handler.removeCallbacks(it) }
        wirelessTimeout = null
    }

    private fun notifyOpenToReconnect() {
        val name = wirelessTarget?.name ?: return
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hopscreen)
            .setContentTitle(getString(R.string.app_name))
            .setSubText(getString(R.string.made_by))
            .setContentText(getString(R.string.wireless_open_to_reconnect, name))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { getSystemService(NotificationManager::class.java).notify(OPEN_TO_RECONNECT_ID, n) }
    }

    /**
     * Notes how long after the plug-in this cable start came (#158). The attach screen puts the plug-in time
     * in the intent. A start that Android refused and made again later carries the same time, so it shows as late.
     */
    private fun noteCableStart(intent: Intent) {
        val attachedAt = intent.getLongExtra(EXTRA_ATTACHED_AT, 0L)
        val delayMs = if (attachedAt > 0) SystemClock.elapsedRealtime() - attachedAt else -1L
        replugNotice.cableStarted(delayMs)
        if (delayMs >= 0) serviceLog.log("cable session start ${delayMs}ms after the plug-in${if (ReplugNotice.isLateStart(delayMs)) " (late)" else ""}")
    }

    /**
     * Asks the driver to plug the cable in again: the car stopped serving the link after a late start (#158).
     */
    private fun notifyReplug(reason: String) =
        postReplug(R.string.replug_title, R.string.replug_text, "re-plug notice", "the car stopped answering after a late start", "session ended: $reason")

    /** Asks the driver to plug the cable in again: the car stops the music, because its Bluetooth connected after the cable (#233). */
    private fun notifyMusicStopped() =
        postReplug(R.string.replug_music_title, R.string.replug_music_text, "late bluetooth: notice", "the music stopped by itself", null)

    /**
     * Posts one of the two notices that ask for a new plug-in. Both have the same ID, so only one can show.
     * It pops up with a sound (#218), so it does not use this service's quiet channel. A locked phone does
     * not hide its text, which holds nothing private. [name], [why] and [detail] are for the log.
     */
    private fun postReplug(title: Int, body: Int, name: String, why: String, detail: String?) {
        val inBrackets = detail?.let { " ($it)" }.orEmpty()
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            serviceLog.log("$name not shown: notifications are off$inBrackets")
            return
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val text = getString(body)
        val channel = AndroidAutoServer.driverChannel(this)
        val n = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_stat_hopscreen)
            // No "Made by" line here: it takes the room of the title, and a driver reads the title at a glance.
            .setContentTitle(getString(title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Android 16 groups an app's notices that have no group, and it silences each notice that joins. So this
            // one has a group of its own: it pops up when "Android Auto needs a tap" or an update notice still shows.
            .setGroup(REPLUG_GROUP)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        val manager = getSystemService(NotificationManager::class.java)
        val posted = runCatching { manager.notify(REPLUG_ID, n) }
        // The user can turn the channel off. Android then drops the notice and gives no error.
        val importance = runCatching { manager.getNotificationChannel(channel)?.importance }.getOrNull()
        serviceLog.log(when {
            posted.isFailure -> "$name not shown: ${posted.exceptionOrNull()?.javaClass?.simpleName}"
            importance == NotificationManager.IMPORTANCE_NONE -> "$name not shown: its channel $channel is off$inBrackets"
            else -> "$name shown: $why (${detail?.let { "$it, " }.orEmpty()}channel importance ${importance ?: "unknown"})"
        })
    }

    private fun cancelReplug() {
        runCatching { getSystemService(NotificationManager::class.java).cancel(REPLUG_ID) }
    }

    /** Transport-level failure, as opposed to a clean close. An unplug fails a read or a write too. */
    private fun isTransportIoFailure(reason: String): Boolean =
        reason.contains("read failed", ignoreCase = true) || reason.contains("write failed", ignoreCase = true) ||
            reason.startsWith("watchdog")

    private fun scheduleTransportReconnect() {
        val accessory = pendingAccessory ?: return
        val qd = accessory.manufacturer == QdTransport.MANUFACTURER
        // QDLink keeps trying while plugged in; an unplug still stops the service through detachReceiver.
        if (!qd && transportReconnectAttempts >= MAX_TRANSPORT_RECONNECT_ATTEMPTS) {
            Log.w(TAG, "scheduleTransportReconnect: giving up after $transportReconnectAttempts attempts")
            stopSelfCleanly()
            return
        }
        transportReconnectAttempts++
        val delayMs = if (qd) QD_RECONNECT_DELAYS_MS[minOf(transportReconnectAttempts, QD_RECONNECT_DELAYS_MS.size) - 1]
            else TRANSPORT_RECONNECT_BASE_DELAY_MS * (1L shl (transportReconnectAttempts - 1))
        Log.i(TAG, "scheduleTransportReconnect: attempt $transportReconnectAttempts in ${delayMs}ms")
        val runnable = Runnable {
            transportReconnectRunnable = null
            if (!stopping) beginSession(accessory)
        }
        transportReconnectRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private var cleaningUp = false

    private fun stopSelfCleanly() {
        // A session stopped in here reports ERROR, which reaches maybeScheduleReconnect and calls back in.
        if (cleaningUp) return
        cleaningUp = true
        try {
            cleanUp()
        } finally {
            cleaningUp = false
        }
    }

    private fun cleanUp() {
        // A stopping service must not be put back in the foreground for the microphone.
        micRetry.clear()
        replugNotice.plugInOver()
        transportReconnectRunnable?.let { handler.removeCallbacks(it) }
        transportReconnectRunnable = null
        closeWireless(disconnect = true)
        session?.stop()
        session = null
        // Wireless sessions leave Android Auto running for a handover; the service ending is the last owner.
        io.github.mohammedelsayedahmed.hopscreen.aa.AaSessionProbe.active?.stop()
        // Searching phases end with the service; NOT_FOUND, FAILED and WIFI_OFF stay for Home.
        ConnectionStateHolder.update {
            val active = it.wireless == WirelessPhase.SEARCHING || it.wireless == WirelessPhase.CONNECTING || it.wireless == WirelessPhase.RECONNECTING
            it.copy(link = CarLink.NONE, wireless = if (active) WirelessPhase.IDLE else it.wireless,
                carName = null, carIdentity = null).let { end -> if (accessoryGone) notConnected(end) else end }
        }
        accessoryGone = false
        sniffer?.stop()
        adbProbe?.stop()
        adbProbe = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hopscreen:usb-link").apply {
            setReferenceCounted(false)
            acquire(/* no timeout — released explicitly on stop/destroy */)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.fgs_channel), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun updateNotification(snapshot: ConnectionSnapshot) {
        maybeScheduleReconnect(snapshot)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(snapshot))
    }

    private fun buildNotification(snapshot: ConnectionSnapshot): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, UsbLinkForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

        // Drivers see this on every drive, so plain words; the raw error stays in the logs.
        val carName = wirelessTarget?.name ?: snapshot.carName ?: ""
        val statusText = when {
            snapshot.link == CarLink.WIRELESS && snapshot.wireless == WirelessPhase.RECONNECTING ->
                getString(R.string.fgs_reconnecting_wireless, carName)
            snapshot.link == CarLink.WIRELESS && snapshot.phase == ConnectionPhase.STREAMING ->
                getString(R.string.fgs_connected_wireless, carName)
            else -> cableStatus(snapshot)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hopscreen)
            .setContentTitle(getString(R.string.app_name))
            .setSubText(getString(R.string.made_by))
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, getString(R.string.fgs_stop), stopIntent)
            .build()
    }

    private fun cableStatus(snapshot: ConnectionSnapshot): String {
        val car = snapshot.carName
        return when (snapshot.phase) {
            ConnectionPhase.STREAMING -> if (car != null) getString(R.string.fgs_connected_named, car) else getString(R.string.fgs_connected)
            ConnectionPhase.ERROR -> getString(R.string.fgs_problem)
            ConnectionPhase.SNIFFING -> "Diagnostic sniffer running (${snapshot.bytesRead} bytes)"
            else -> if (car != null) getString(R.string.fgs_connecting_named, car) else getString(R.string.fgs_connecting)
        }
    }

    companion object {
        private const val TAG = "UsbLinkForegroundService"
        private const val ACTION_ADD_MICROPHONE = "io.github.mohammedelsayedahmed.hopscreen.service.action.ADD_MICROPHONE"

        /** The service of this process between onCreate and onDestroy. Main thread only. */
        @android.annotation.SuppressLint("StaticFieldLeak") // onDestroy clears it
        private var running: UsbLinkForegroundService? = null
        private var micAnswer: ((MicAnswer) -> Unit)? = null

        /** Whether Android Auto can hear the driver through this service while no app screen shows. Main thread only. */
        @android.annotation.SuppressLint("InlinedApi") // Android 10 has no microphone type; the constant is a plain int.
        internal fun microphone(context: Context): VoiceMic {
            val service = running
            val allowed = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
            return VoiceDecisions.mic(
                Build.VERSION.SDK_INT, allowed,
                serviceRuns = service != null && service.holdsCarLinkType(),
                micTypeHeld = service != null && service.foregroundServiceType and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0,
                askedInFront = service != null && service.micAskedInFront,
            )
        }

        /**
         * Asks the running service for the microphone type, and gives its answer to [onResult]. Call it on the
         * main thread while [appOnTop]: Android looks at the caller's screen at this start. A plain
         * startService is enough, because the service already runs in the foreground.
         */
        internal fun addMicrophone(activity: android.app.Activity, onResult: (MicAnswer) -> Unit) {
            if (running == null) return onResult(MicAnswer.REFUSED)
            micAnswer = onResult
            runCatching { activity.startService(Intent(activity, UsbLinkForegroundService::class.java).setAction(ACTION_ADD_MICROPHONE)) }
                .onFailure {
                    micAnswer = null
                    onResult(MicAnswer.REFUSED)
                }
        }

        private const val CHANNEL_ID = "usb_link"
        private const val NOTIFICATION_ID = 1
        private const val MAX_TRANSPORT_RECONNECT_ATTEMPTS = 4
        private const val TRANSPORT_RECONNECT_BASE_DELAY_MS = 2_000L
        /** QDLink ignores a cable session within 6 s of the last one (Shams-eldin's Emgrand Auto, from QDLink's code). */
        private val QD_RECONNECT_DELAYS_MS = longArrayOf(6_000, 6_000, 10_000, 30_000, 60_000)
        private const val OPEN_TO_RECONNECT_ID = 4
        private const val REPLUG_ID = 5
        private const val REPLUG_GROUP = "replug"
        private const val SEARCH_TIMEOUT_MS = 30_000L
        private const val CONNECT_TIMEOUT_MS = 30_000L
        private const val RECONNECT_WINDOW_MS = 120_000L
        private const val HELLO_WAIT_MS = 3_000L

        const val ACTION_START_SNIFFER = "io.github.mohammedelsayedahmed.hopscreen.service.action.START_SNIFFER"
        const val ACTION_START_ADB_PROBE = "io.github.mohammedelsayedahmed.hopscreen.service.action.START_ADB_PROBE"
        const val ACTION_STOP = "io.github.mohammedelsayedahmed.hopscreen.service.action.STOP"
        const val ACTION_START_SESSION = "io.github.mohammedelsayedahmed.hopscreen.service.action.START_SESSION"
        /** The plug-in time of a cable start, in [SystemClock.elapsedRealtime] milliseconds (#158). */
        const val EXTRA_ATTACHED_AT = "attached_at"
        /** A session that just failed stops the service; a leftover ERROR seen by a later update must not. */
        internal fun shouldStopOnError(previous: ConnectionPhase?, snapshot: ConnectionSnapshot): Boolean =
            snapshot.phase == ConnectionPhase.ERROR && previous != ConnectionPhase.ERROR && snapshot.link != CarLink.WIRELESS

        /** The end of the reconnect tries with no accessory attached is no error: the car is just gone (#147). */
        internal fun notConnected(end: ConnectionSnapshot): ConnectionSnapshot =
            if (end.phase == ConnectionPhase.ERROR) end.copy(phase = ConnectionPhase.DISCONNECTED, lastError = null) else end

        /** Null keeps trying: inside the mid-drive window a failed attempt goes back to scanning. */
        internal fun afterFailedAttempt(reconnectUntil: Long, now: Long): WirelessPhase? =
            if (now < reconnectUntil) null else WirelessPhase.FAILED

        const val ACTION_START_WIRELESS = "io.github.mohammedelsayedahmed.hopscreen.service.action.START_WIRELESS"
        const val EXTRA_CAR_ADDRESS = "car_address"
        const val EXTRA_CAR_NAME = "car_name"

        /**
         * True while Android counts a screen of this app as the one on top: on an unlocked phone, or over the
         * lock screen. A resumed activity behind the lock screen is only "top sleeping", and gets no microphone.
         */
        internal fun appOnTop(): Boolean {
            val importance = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance
            return HopscreenApplication.inFront && importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }
    }
}
