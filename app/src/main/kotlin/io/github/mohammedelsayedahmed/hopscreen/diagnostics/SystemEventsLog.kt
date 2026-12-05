package io.github.mohammedelsayedahmed.hopscreen.diagnostics

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

/**
 * Logs what happens on the phone around the app: screen on and off, unlock, charging, battery
 * saver, heat, USB (cable, accessory mode, functions), Wi-Fi, Bluetooth, airplane mode and the
 * default network. No network names, no locations, no notification content.
 */
object SystemEventsLog {
    private const val USB_STATE = "android.hardware.usb.action.USB_STATE"
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val logger = DiagnosticLogger(app, "system", LogCategory.SYSTEM)
        val power = app.getSystemService(PowerManager::class.java)
        logger.log("power: battery=${battery(app)} saver=${power.isPowerSaveMode} " +
            "ignoresBatteryOptimizations=${power.isIgnoringBatteryOptimizations(app.packageName)} " +
            "standbyBucket=${runCatching { bucket(app.getSystemService(android.app.usage.UsageStatsManager::class.java).appStandbyBucket) }.getOrNull()}")
        val filter = IntentFilter().apply {
            listOf(
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT,
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,
                Intent.ACTION_AIRPLANE_MODE_CHANGED, USB_STATE, UsbManager.ACTION_USB_ACCESSORY_DETACHED,
                UsbManager.ACTION_USB_DEVICE_ATTACHED, UsbManager.ACTION_USB_DEVICE_DETACHED,
                WifiManager.WIFI_STATE_CHANGED_ACTION, BluetoothAdapter.ACTION_STATE_CHANGED,
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED,
            ).forEach(::addAction)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                runCatching { describe(c, intent) }.getOrNull()?.let(logger::log)
            }
        }
        // Exported on purpose: some of these come from system apps outside the core system process
        // (SystemUI sends the unlock, the Bluetooth app sends connect and disconnect), and a
        // not-exported receiver drops those. All the actions are protected broadcasts, so only the
        // system can send them; another app cannot fake a line.
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        power.addThermalStatusListener(app.mainExecutor) { logger.log("heat: thermal status ${thermal(it)}") }
        runCatching { watchNetwork(app, logger) }.onFailure { logger.log("network watch not started: $it") }
    }

    // Bluetooth details need BLUETOOTH_CONNECT; without it they stay out (runCatching), the event still logs.
    @android.annotation.SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // Bundle.get: the USB_STATE extras are all booleans, read untyped.
    private fun describe(c: Context, intent: Intent): String? = when (intent.action) {
        Intent.ACTION_SCREEN_ON -> "screen on"
        Intent.ACTION_SCREEN_OFF -> "screen off"
        Intent.ACTION_USER_PRESENT -> "phone unlocked"
        Intent.ACTION_POWER_CONNECTED -> "charger connected, battery=${battery(c)}"
        Intent.ACTION_POWER_DISCONNECTED -> "charger disconnected, battery=${battery(c)}"
        PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> "battery saver ${if (c.getSystemService(PowerManager::class.java).isPowerSaveMode) "on" else "off"}"
        Intent.ACTION_AIRPLANE_MODE_CHANGED -> "airplane mode ${if (intent.getBooleanExtra("state", false)) "on" else "off"}"
        USB_STATE -> "usb: " + usbState(intent.extras?.keySet()?.associateWith { intent.extras?.get(it) }.orEmpty())
        UsbManager.ACTION_USB_ACCESSORY_DETACHED -> "usb accessory detached: " +
            IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)?.let { "${it.manufacturer}/${it.model}" }
        UsbManager.ACTION_USB_DEVICE_ATTACHED, UsbManager.ACTION_USB_DEVICE_DETACHED ->
            "usb device ${if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) "attached" else "detached"}: " +
                IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)?.let { "vendor=${it.vendorId} product=${it.productId}" }
        WifiManager.WIFI_STATE_CHANGED_ACTION -> when (intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1)) {
            WifiManager.WIFI_STATE_ENABLED -> "wifi on"
            WifiManager.WIFI_STATE_DISABLED -> "wifi off"
            else -> null // enabling / disabling: the next line says where it ended
        }
        BluetoothAdapter.ACTION_STATE_CHANGED -> when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
            BluetoothAdapter.STATE_ON -> "bluetooth on"
            BluetoothAdapter.STATE_OFF -> "bluetooth off"
            else -> null
        }
        BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
            val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            val kind = runCatching { device?.bluetoothClass?.majorDeviceClass?.let(::bluetoothKind) }.getOrNull()
            "bluetooth ${if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) "connected" else "disconnected"}: " +
                "${kind ?: "device"} ${runCatching { device?.address }.getOrNull() ?: ""}".trim()
        }
        else -> null
    }

    /** The USB_STATE extras as `connected configured functions=accessory,adb`; false flags are left out. */
    internal fun usbState(extras: Map<String, Any?>): String {
        val flags = listOf("connected", "configured", "host_connected", "unlocked").filter { extras[it] == true }
        val functions = extras.filter { (k, v) -> v == true && k !in setOf("connected", "configured", "host_connected", "unlocked") }.keys.sorted()
        return (flags + (if (functions.isEmpty()) emptyList() else listOf("functions=" + functions.joinToString(","))))
            .joinToString(" ").ifEmpty { "disconnected" }
    }

    private fun watchNetwork(context: Context, logger: DiagnosticLogger) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            private var last: String? = null
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                // Signal strength changes call this often; log only a change of kind or validation.
                val now = network(caps)
                if (now != last) logger.log("network: $now")
                last = now
            }
            override fun onLost(network: Network) {
                last = null
                logger.log("network: none")
            }
        })
    }

    internal fun network(caps: NetworkCapabilities): String {
        val kinds = listOf(
            NetworkCapabilities.TRANSPORT_WIFI to "wifi", NetworkCapabilities.TRANSPORT_CELLULAR to "mobile",
            NetworkCapabilities.TRANSPORT_ETHERNET to "ethernet", NetworkCapabilities.TRANSPORT_VPN to "vpn",
            NetworkCapabilities.TRANSPORT_BLUETOOTH to "bluetooth",
        ).filter { caps.hasTransport(it.first) }.joinToString("+") { it.second }.ifEmpty { "other" }
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return "$kinds${if (validated) " (internet ok)" else " (no internet yet)"}"
    }

    private fun battery(c: Context): String {
        val i = ContextCompat.registerReceiver(c, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            ?: return "unknown"
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val temp = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val pct = if (level >= 0 && scale > 0) "${level * 100 / scale}%" else "unknown"
        return if (temp == Int.MIN_VALUE) pct else "$pct ${temp / 10}.${temp % 10}C"
    }

    private fun bucket(b: Int) = when (b) {
        5 -> "exempted"
        10 -> "active"
        20 -> "working_set"
        30 -> "frequent"
        40 -> "rare"
        45 -> "restricted"
        else -> "bucket$b"
    }

    private fun thermal(status: Int) = listOf("none", "light", "moderate", "severe", "critical", "emergency", "shutdown")
        .getOrElse(status) { "status$status" }

    private fun bluetoothKind(major: Int) = when (major) {
        android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO -> "audio"
        android.bluetooth.BluetoothClass.Device.Major.PHONE -> "phone"
        android.bluetooth.BluetoothClass.Device.Major.COMPUTER -> "computer"
        android.bluetooth.BluetoothClass.Device.Major.WEARABLE -> "wearable"
        else -> "device"
    }
}
