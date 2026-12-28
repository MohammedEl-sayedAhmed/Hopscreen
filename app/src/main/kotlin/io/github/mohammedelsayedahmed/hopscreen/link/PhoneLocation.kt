package io.github.mohammedelsayedahmed.hopscreen.link

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper

/**
 * The one request for the phone's location, one value a second (#261, AgDR-0033). The reply to the car (#3) and the
 * speed on Home share it, so that two parts of the app never ask the phone twice.
 *
 * The request runs only while somebody is in [add]. It checks no permission: each client does that before it comes.
 * Any thread. The values come on the main thread.
 */
internal class PhoneLocation(private val context: Context) {

    /** Somebody who reads the location. [everyProvider]: all providers that are on, as the car gets them. Else the GPS alone. */
    class Client(val everyProvider: Boolean, val onLocation: (Location) -> Unit)

    private val clients = LinkedHashSet<Client>()
    private var asked: List<String> = emptyList()
    private val listener = LocationListener { location -> current().forEach { it.onLocation(location) } }

    /** Starts the values for [client]. False when a provider refused: then nothing new runs, and [client] gets nothing. */
    @Synchronized
    fun add(client: Client): Boolean {
        clients += client
        return try {
            follow()
            true
        } catch (_: Exception) {
            clients -= client
            // What ran for the others runs again.
            runCatching { follow() }
            false
        }
    }

    @Synchronized
    fun remove(client: Client) {
        if (clients.remove(client)) runCatching { follow() }
    }

    @Synchronized
    private fun current(): List<Client> = clients.toList()

    /** Brings the request to what the clients need now. One listener serves every provider. */
    // Each client checked the permission before it came.
    @SuppressLint("MissingPermission")
    private fun follow() {
        val lm = context.getSystemService(LocationManager::class.java)
        val wanted = when {
            clients.isEmpty() -> emptyList()
            clients.any { it.everyProvider } -> (lm.getProviders(true) + LocationManager.GPS_PROVIDER.takeIf { clients.any { c -> !c.everyProvider } }).filterNotNull().distinct()
            else -> listOf(LocationManager.GPS_PROVIDER)
        }
        if (wanted == asked) return
        if (asked.isNotEmpty()) lm.removeUpdates(listener)
        asked = emptyList()
        try {
            wanted.forEach { lm.requestLocationUpdates(it, 1000L, 0f, listener, Looper.getMainLooper()) }
            asked = wanted
        } catch (e: Exception) {
            // A provider can refuse after others took the listener: remove it from all of them.
            runCatching { lm.removeUpdates(listener) }
            throw e
        }
    }

    companion object {
        @Volatile private var shared: PhoneLocation? = null

        /** The request of this app. */
        fun shared(context: Context): PhoneLocation =
            shared ?: synchronized(this) { shared ?: PhoneLocation(context.applicationContext).also { shared = it } }
    }
}
