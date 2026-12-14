package io.github.mohammedelsayedahmed.hopscreen.car

import android.content.Context
import androidx.core.content.edit
import io.github.mohammedelsayedahmed.hopscreen.connection.CarIdentity
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import java.util.concurrent.Executors

/**
 * The driver's answers about car names, kept on the phone only. A separate file from the app
 * settings, so that a typed name never goes into the settings log.
 */
object CarNameStore {
    private const val PREFS = "car_names"
    private const val LAST = "last"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun userName(context: Context, key: String): String? = prefs(context).getString("name:$key", null)
    fun confirmed(context: Context, key: String): Boolean = prefs(context).getBoolean("ok:$key", false)

    /** The name shown for the last car, so the next connection can show it before the car speaks. */
    fun last(context: Context): String? = prefs(context).getString(LAST, null)

    /** What the car or the car tables say about the last car, for the exported logs. Never a name the driver typed. */
    fun lastCar(context: Context): CarFacts? {
        val p = prefs(context)
        val name = p.getString("last_car_name", null) ?: return null
        return CarFacts(p.getString("last_car_make", null), name, p.getString("last_car_project", null))
    }

    internal fun setLastCar(context: Context, facts: CarFacts) = prefs(context).edit {
        putString("last_car_make", facts.make)
        putString("last_car_name", facts.name)
        putString("last_car_project", facts.project)
    }

    internal fun setLast(context: Context, name: String) = prefs(context).edit { putString(LAST, name) }
    internal fun setConfirmed(context: Context, key: String) = prefs(context).edit { putBoolean("ok:$key", true) }
    internal fun setUserName(context: Context, key: String, name: String?) = prefs(context).edit {
        if (name == null) remove("name:$key") else putString("name:$key", name)
        putBoolean("ok:$key", true)
    }
}

/** The make, the name and the maker's project code of a car, as the car or the car tables give them. Null parts are not known. */
data class CarFacts(val make: String?, val name: String, val project: String?)

/**
 * Finds the car's name as soon as the car says who it is, with no step for the driver, and puts
 * it in [ConnectionStateHolder]. The driver can then confirm it, or type another one.
 */
object CarIdentityFinder {
    // The QDLink table read touches files; keep it off the link's reader thread.
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "car-name").apply { isDaemon = true } }

    private class Found(val codes: CarCodes, val row: CarTableRow?)
    @Volatile private var found: Found? = null

    /** The car sent [codes]: look the name up and show it. */
    fun onCar(context: Context, codes: CarCodes, logger: DiagnosticLogger) {
        val app = context.applicationContext
        worker.execute {
            val (table, row) = QdlinkCarTable.lookup(app, codes)
            if (row != null) {
                io.github.mohammedelsayedahmed.hopscreen.usage.Usage.carTable(codes.key, CarNames.makeOf(row), row.project)
            }
            val car = Found(codes, row)
            found = car
            val name = CarNames.resolve(codes, CarNameStore.userName(app, codes.key), row)
            logger.log(CarNames.logLine(codes, name, table))
            publish(app, car, name)
        }
    }

    /** "Yes" on "Is this your car?". */
    fun confirm(context: Context) {
        val identity = ConnectionStateHolder.snapshot.carIdentity ?: return
        CarNameStore.setConfirmed(context.applicationContext, identity.key)
        ConnectionStateHolder.update { it.copy(carIdentity = it.carIdentity?.copy(confirmed = true)) }
    }

    /** The driver typed [name] for this car; null goes back to the name from the car. */
    fun setUserName(context: Context, name: String?) {
        val car = found ?: return
        val app = context.applicationContext
        CarNameStore.setUserName(app, car.codes.key, name?.trim()?.takeIf { it.isNotEmpty() })
        publish(app, car, CarNames.resolve(car.codes, CarNameStore.userName(app, car.codes.key), car.row))
    }

    private fun publish(context: Context, car: Found, name: CarName?) {
        // A typed name never becomes the "last" name: at the next start the app shows that name
        // before it knows who typed it, and the link log would write it in full.
        val fromCar = CarNames.fromCar(car.codes, car.row)
        fromCar?.let {
            CarNameStore.setLast(context, it.name)
            CarNameStore.setLastCar(context, CarFacts(it.make, it.name, it.project))
        }
        val identity = CarIdentity(
            key = car.codes.key,
            nameFromCar = fromCar?.name,
            fromUser = name?.source == NameSource.USER,
            // With no name there is nothing to confirm; "Name this car" stays open instead.
            confirmed = name == null || CarNameStore.confirmed(context, car.codes.key),
        )
        ConnectionStateHolder.update { it.copy(carName = name?.name, carIdentity = identity) }
    }
}
