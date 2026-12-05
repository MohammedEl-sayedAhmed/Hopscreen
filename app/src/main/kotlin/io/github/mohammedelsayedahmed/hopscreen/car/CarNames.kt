package io.github.mohammedelsayedahmed.hopscreen.car

import java.security.MessageDigest

/**
 * The codes a car sends about itself, plus its own name field. QDLink cars send `CarFactory`,
 * `CarType` and `HUFactory` in `CAR_INFO`, and often an empty `CarName`. CarbitLink cars send
 * no codes, only `carBrand` and `carModel`.
 */
data class CarCodes(
    /** `CarFactory`: the car maker's code, for example 003 (Geely). */
    val maker: String,
    /** `CarType`: the code of the car type, for example 2CC. */
    val type: String,
    /** `HUFactory`: the code of the maker of the car's screen unit, for example 107. */
    val headUnit: String,
    /** The name the car gives itself, if any. */
    val ownName: String?,
    /** The first 12 hex digits of the SHA-256 of the car's ID, so two cars of one model keep their own names. */
    val idHash: String?,
) {
    val hasCodes: Boolean get() = maker.isNotEmpty() && type.isNotEmpty()

    /** The key of this car's saved name on the phone. It holds no raw ID. */
    val key: String get() = "$maker/$type/$headUnit" + (idHash?.let { "#$it" } ?: "")

    companion object {
        fun of(maker: String?, type: String?, headUnit: String?, ownName: String?, carId: String?) = CarCodes(
            maker = maker.orEmpty().trim().uppercase(),
            type = type.orEmpty().trim().uppercase(),
            headUnit = headUnit.orEmpty().trim().uppercase(),
            ownName = ownName?.trim()?.takeIf { it.isNotEmpty() && CarNames.isShowable(it) },
            idHash = carId?.trim()?.takeIf { it.isNotEmpty() }?.let(::hash),
        )

        private fun hash(id: String): String =
            MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
    }
}

/** One row of the QDLink app's car table (`linkmanager.db3`), with the columns the app uses. */
data class CarTableRow(
    val maker: String,
    val type: String,
    val headUnit: String,
    /** `factory`: the maker as the table writes it, for example `Geely` or `CAQC`. */
    val make: String,
    /** `type`: the maker's project code, for example `SS11-A1`. */
    val project: String,
    /** `name`: often empty or 待定 ("to be decided") for new cars, so the app does not show it. */
    val name: String?,
)

/** What the QDLink table lookup found. */
enum class TableResult(val log: String) {
    NOT_INSTALLED("QDLink app not installed"),
    UNTRUSTED("QDLink app signature not recognized"),
    NO_ROW("no row in the QDLink table"),
    FOUND("row found in the QDLink table"),
    FAILED("QDLink table not readable"),
    NOT_TRIED("QDLink table not used"),
}

/** Where the shown name came from. */
enum class NameSource(val log: String) {
    USER("user"),
    CAR("car"),
    QDLINK_TABLE("QDLink table"),
    HOPSCREEN_LIST("Hopscreen list"),
}

/** The car's shown name and how the app found it. */
data class CarName(val name: String, val source: NameSource, val make: String?, val project: String?)

/**
 * Hopscreen's own list of car facts. It is written by us and holds only facts checked in a real
 * car or from a public source. It is not a copy of the QDLink table.
 */
internal object KnownCars {
    /**
     * Maker code (`CarFactory`) to make. 00C and 010 are left out: QDLink uses 00C for several
     * makers, and the maker of 010 is not clear.
     */
    val makesByCode = mapOf(
        "001" to "Chery",
        "002" to "Changan",
        "003" to "Geely",
        "004" to "FAW",
        "006" to "SAIC-GM-Wuling",
        "007" to "BAIC",
        "009" to "GAC",
        "00B" to "Qoros",
        "00E" to "Dongfeng",
        "00F" to "Brilliance",
        "011" to "Dongfeng Forthing",
        "012" to "BAIC",
        "014" to "Proton",
        "015" to "VinFast",
        "016" to "Maxus",
        "018" to "Leapmotor",
    )

    /** The QDLink table's `factory` text to make, for the texts that are not a plain make name. */
    val makesByTableName = mapOf(
        "CAQC" to "Chery",
        "CA" to "Changan",
        "GEELY" to "Geely",
        "MAXUS" to "Maxus",
        "FAW" to "FAW",
        "SGMW" to "SAIC-GM-Wuling",
        "BJEV" to "BAIC",
        "BAICYX" to "BAIC",
        "GAC" to "GAC",
        "QOROS" to "Qoros",
        "CBA" to "Brilliance",
        "DFM" to "Dongfeng",
        "LZM" to "Dongfeng Forthing",
        "PROTON" to "Proton",
        "VINFAST" to "VinFast",
        "LEAP" to "Leapmotor",
    )

    /** Maker code and type code to the maker's project code, for cars checked in a real car. */
    val projects = mapOf(
        ("003" to "2CC") to "SS11", // Geely Emgrand, 4th generation: test car of 2026-12-04
    )

    /** Maker code and project code (without its variant, see [baseProject]) to the model name. */
    val models = mapOf(
        ("003" to "SS11") to "Emgrand", // Geely's code for the 4th-generation Emgrand (2021 on)
    )
}

object CarNames {
    /** Longest text the app shows or logs from a car or a table. */
    const val MAX_TEXT = 40

    /** Short text with no control characters: safe to show and to log. */
    fun isShowable(text: String): Boolean = text.length <= MAX_TEXT && text.none { it.isISOControl() }

    /** A table row the app can use: codes and texts of a sane size, with no control characters. */
    fun isSane(row: CarTableRow): Boolean =
        listOf(row.maker, row.type, row.headUnit).all { it.length <= 8 && it.none { c -> c.isISOControl() } } &&
            isShowable(row.make) && isShowable(row.project)

    /** `SS11-A1` -> `SS11`, `C10_i_L` -> `C10`: the project code without the variant. */
    fun baseProject(project: String): String = project.trim().substringBefore('-').substringBefore('_').uppercase()

    /** The row for these codes: same maker, type and head unit; else the first row with the same maker and type. */
    fun pick(rows: List<CarTableRow>, codes: CarCodes): CarTableRow? {
        val same = rows.filter { it.maker.equals(codes.maker, true) && it.type.equals(codes.type, true) }
        return same.firstOrNull { it.headUnit.equals(codes.headUnit, true) } ?: same.firstOrNull()
    }

    /** The make for a table row: Hopscreen's name for the table's text, else the text itself. */
    fun makeOf(row: CarTableRow): String? {
        val text = row.make.trim().takeIf { it.isNotEmpty() } ?: return null
        return KnownCars.makesByTableName[text.uppercase()] ?: text
    }

    /**
     * The name to show, in this order: the user's saved name, the car's own name, then make and
     * model from the codes ([row] from the QDLink table, else Hopscreen's list), then the make
     * only. Null when nothing is known, so the screen says "your car".
     */
    fun resolve(codes: CarCodes, saved: String?, row: CarTableRow?): CarName? {
        val make = row?.let(::makeOf) ?: KnownCars.makesByCode[codes.maker]
        val project = row?.project?.trim()?.takeIf { it.isNotEmpty() } ?: KnownCars.projects[codes.maker to codes.type]
        saved?.trim()?.takeIf { it.isNotEmpty() }?.let { return CarName(it, NameSource.USER, make, project) }
        codes.ownName?.let { return CarName(it, NameSource.CAR, make, project) }
        val model = project?.let { KnownCars.models[codes.maker to baseProject(it)] }
        val source = if (row != null) NameSource.QDLINK_TABLE else NameSource.HOPSCREEN_LIST
        return when {
            make != null && model != null -> CarName("$make $model", source, make, project)
            make != null -> CarName(make, source, make, project)
            else -> null
        }
    }

    /** The name the car gives, without the user's name: for "Use the car's name". */
    fun fromCar(codes: CarCodes, row: CarTableRow?): CarName? = resolve(codes, saved = null, row = row)

    /**
     * One activity-log line. A name the user typed is personal, so only its length is logged.
     * The car's ID is never logged.
     */
    fun logLine(codes: CarCodes, name: CarName?, table: TableResult): String {
        val shown = when {
            name == null -> "unknown (shown as \"your car\")"
            name.source == NameSource.USER -> "name set by user (${name.name.length} chars)"
            else -> "'${name.name}'"
        }
        val parts = mutableListOf("source ${name?.source?.log ?: "none"}")
        if (codes.hasCodes) parts += "maker ${codes.maker}, type ${codes.type}, head unit ${codes.headUnit.ifEmpty { "?" }}"
        name?.project?.let { parts += "project $it" }
        parts += table.log
        return "car: $shown (${parts.joinToString(", ")})"
    }
}
