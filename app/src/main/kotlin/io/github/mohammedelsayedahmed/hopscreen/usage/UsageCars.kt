package io.github.mohammedelsayedahmed.hopscreen.usage

import io.github.mohammedelsayedahmed.hopscreen.car.CarCodes
import io.github.mohammedelsayedahmed.hopscreen.car.CarNames
import io.github.mohammedelsayedahmed.hopscreen.car.KnownCars
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import java.security.MessageDigest
import java.util.Locale

/** The protocol of a car, as `car_month.protocol` sends it. */
enum class CarProtocol(val prop: String) { QDLINK("qdlink"), CARBITLINK("carbitlink") }

/**
 * What a car said about itself in its info message (QDLink `CAR_INFO`, CarbitLink `CLIENT_INFO`), as the link code
 * read it, before any pattern. Only the `usage` thread makes values of `car_month` from it ([UsageCars.facts]). It
 * holds no ID of the car: the ID is only in the hash of [CarCodes.key], which never leaves the phone.
 */
data class CarReport(
    val protocol: CarProtocol,
    /** CarbitLink `carBrand`. Null for a QDLink car. */
    val brand: String? = null,
    /** CarbitLink `carModel`. Null for a QDLink car. */
    val model: String? = null,
    /** CarbitLink `HUName`, the name of the screen unit. Null for a QDLink car. */
    val huName: String? = null,
    /** QDLink `PlatformVersion`. Null for a CarbitLink car. */
    val platformVersion: String? = null,
    /** QDLink `Version`. Null for a CarbitLink car. */
    val version: String? = null,
    /** The screen size as QDLink `CAR_INFO` gives it (`CarWidth`, `CarHeight`); 0 when the message has none. */
    val width: Int = 0,
    val height: Int = 0,
)

/** The best result of a car's sessions, worst first, as `car_month.result` sends it. */
internal enum class CarResult(val prop: String) { FAILED("failed"), STREAMED("streamed"), PICTURE("picture") }

/**
 * What the phone keeps of one car in one month, until the month's `car_month` event. The phone keeps it by
 * [UsageCars.storedKey] of [CarCodes.key]; the key is not part of it, so it never goes into an event.
 *
 * @property facts the props of [UsageTables.CAR_FACTS], already through the patterns, from the car's last session.
 * @property sessions the sessions in which the car said who it is.
 * @property cable a session used the cable.
 * @property wireless a session was wireless.
 * @property result the best result of the sessions.
 * @property screen a value of [UsageTables.CAR_SCREENS].
 * @property portrait the screen is higher than wide.
 */
internal data class CarMonth(
    val facts: Map<String, String>,
    val sessions: Int,
    val cable: Boolean,
    val wireless: Boolean,
    val result: CarResult,
    val screen: String,
    val portrait: Boolean,
) {

    /** The props of the `car_month` event of [month]. */
    fun props(month: String): Map<String, Any> = linkedMapOf<String, Any>("month" to month).apply {
        putAll(facts)
        put("cable", if (cable) 1 else 0)
        put("wireless", if (wireless) 1 else 0)
        put("sessions", UsageCars.sessions(sessions))
        put("result", result.prop)
        put("screen", screen)
        put("portrait", if (portrait) 1 else 0)
    }
}

/**
 * The `car_month` values of AgDR-0019. Each function turns what a car said into a value of a fixed list, or into a
 * text after [UsagePatterns], so no ID and no other text can leave the phone. `CarCodes.ownName` is never used: for a
 * QDLink car it holds `CarName`.
 */
internal object UsageCars {

    /** The most sessions that the phone keeps for one car and month. */
    const val MAX_SESSIONS = 10_000

    /**
     * The most cars that the phone keeps for one month. A car that sends a new ID in each session would otherwise
     * grow usage.json without end. Only [UsageTables.MAX_CARS] of them get an event.
     */
    const val MAX_KEPT = 20

    private val SPACES = Regex("\\s+")

    /** A key as [storedKey] gives it: the SHA-256 in hex. */
    private val STORED_KEY = Regex("[0-9a-f]{64}")

    /**
     * The key by which usage.json keeps a car: the SHA-256 of its [CarCodes.key], in hex. A car can send very long
     * codes, so its key can be long too; this one always has 64 characters. A key that has this form already stays
     * as it is (a `CarCodes.key` always holds a `/`, so it never has this form). Like the key, it never leaves the
     * phone.
     */
    fun storedKey(key: String): String {
        if (STORED_KEY.matches(key)) return key
        return MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** The props of [UsageTables.CAR_FACTS] from the car's [codes] and its [report]. */
    fun facts(codes: CarCodes, report: CarReport): Map<String, String> {
        val qd = report.protocol == CarProtocol.QDLINK
        val makeName = if (qd) KnownCars.makesByCode[codes.maker] else report.brand?.let(::makeOfBrand)
        val projectCode = if (qd) KnownCars.projects[codes.maker to codes.type] else null
        val software = report.platformVersion?.takeIf { it.isNotBlank() } ?: report.version
        return linkedMapOf(
            "protocol" to report.protocol.prop,
            "make" to make(makeName),
            "maker_code" to UsagePatterns.code(codes.maker),
            "type_code" to UsagePatterns.code(codes.type),
            "hu_code" to UsagePatterns.code(codes.headUnit),
            "project" to project(projectCode),
            "brand_text" to if (qd) UsagePatterns.NONE else UsagePatterns.text(report.brand),
            "model_text" to if (qd) UsagePatterns.NONE else UsagePatterns.text(report.model),
            "hu_name" to if (qd) UsagePatterns.NONE else UsagePatterns.text(report.huName),
            "car_sw" to if (qd) UsagePatterns.version(software) else UsagePatterns.NONE,
        )
    }

    /** A make name, such as `Dongfeng Forthing`, as a value of [UsageTables.CAR_MAKES], or `other`. */
    fun make(name: String?): String {
        val value = name.orEmpty().trim().lowercase(Locale.ROOT).replace(SPACES, "-")
        return if (value in UsageTables.CAR_MAKES.values) value else UsagePatterns.OTHER
    }

    /** The CarbitLink `carBrand` as a make: Hopscreen's name for a QDLink table text such as `CAQC`, else the text. */
    private fun makeOfBrand(brand: String): String = KnownCars.makesByTableName[brand.trim().uppercase(Locale.ROOT)] ?: brand

    /** The project base of [project], such as `SS11` for `SS11-A1`, after its pattern, or `none`. */
    fun project(project: String?): String =
        project?.takeIf { it.isNotBlank() }?.let { UsagePatterns.project(CarNames.baseProject(it)) } ?: UsagePatterns.NONE

    /** A screen of [width] x [height], long side first, as a value of [UsageTables.CAR_SCREENS]. */
    fun screen(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return UsagePatterns.NONE
        val value = "${maxOf(width, height)}x${minOf(width, height)}"
        return if (value in UsageTables.CAR_SCREENS.values) value else UsagePatterns.OTHER
    }

    /** The sessions of a car in a month as a range of [UsageTables.CAR_SESSIONS]. */
    fun sessions(n: Int): String = when {
        n <= 1 -> "1"
        n <= 5 -> "2-5"
        n <= 20 -> "6-20"
        else -> "21+"
    }

    /**
     * The car said who it is with [facts] in a session over [link]. [again] is true when the same car said it before
     * in this session, so the session counts once. [result] is the session's result so far, and [screen] the first
     * screen size of the session, or null.
     */
    fun said(
        old: CarMonth?,
        facts: Map<String, String>,
        again: Boolean,
        link: CarLink,
        result: CarResult,
        screen: Pair<Int, Int>?,
    ): CarMonth {
        val sessions = if (old == null) 1 else (old.sessions + if (again) 0 else 1).coerceAtMost(MAX_SESSIONS)
        val base = old ?: CarMonth(facts, 0, false, false, CarResult.FAILED, UsagePatterns.NONE, false)
        val next = base.copy(
            facts = facts,
            sessions = sessions,
            cable = base.cable || link == CarLink.CABLE,
            wireless = base.wireless || link == CarLink.WIRELESS,
        )
        return withScreen(withResult(next, result), screen)
    }

    /** [car] with the better of its result and [result]. */
    fun withResult(car: CarMonth, result: CarResult): CarMonth =
        if (result > car.result) car.copy(result = result) else car

    /** [car] with the screen of [size], when it is known. */
    fun withScreen(car: CarMonth, size: Pair<Int, Int>?): CarMonth {
        val (w, h) = size ?: return car
        if (w <= 0 || h <= 0) return car
        return car.copy(screen = screen(w, h), portrait = h > w)
    }

    /**
     * [car] with the make and the project from the QDLink app's car table: [makeName] as [CarNames.makeOf] gives
     * it, and the row's [projectCode]. A part that the row does not have stays. A row value that becomes `other` or
     * `none` does not take the place of a real value from Hopscreen's own list.
     */
    fun fromTable(car: CarMonth, makeName: String?, projectCode: String?): CarMonth {
        val next = LinkedHashMap(car.facts)
        makeName?.takeIf { it.isNotBlank() }?.let { next["make"] = rowOrKnown(make(it), car.facts["make"]) }
        projectCode?.takeIf { it.isNotBlank() }?.let { next["project"] = rowOrKnown(project(it), car.facts["project"]) }
        return car.copy(facts = next)
    }

    /** The [row] value, unless it is `other` or `none` and the [known] value is a real one. */
    private fun rowOrKnown(row: String, known: String?): String {
        fun unknown(value: String) = value == UsagePatterns.OTHER || value == UsagePatterns.NONE
        return if (unknown(row) && known != null && !unknown(known)) known else row
    }

    /**
     * The `car_month` events of [month] from its [cars], with [system]: at most [UsageTables.MAX_CARS], the cars with
     * the most sessions first, then the better result, then the key order. The keys only sort; no key goes into an
     * event.
     */
    fun events(month: String, cars: Map<String, CarMonth>, system: Map<String, Any>): List<UsageEvent> =
        cars.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, CarMonth>> { it.value.sessions }
                    .thenByDescending { it.value.result }
                    .thenBy { it.key },
            )
            .take(UsageTables.MAX_CARS)
            .map { UsageEvent(UsageTables.CAR_MONTH, it.value.props(month), system) }
}
