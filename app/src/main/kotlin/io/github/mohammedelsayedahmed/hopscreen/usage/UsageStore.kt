package io.github.mohammedelsayedahmed.hopscreen.usage

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** The counts of one ISO week: the days of use as bits (Monday is bit 0), and each [WeekCount] by its prop. */
internal data class WeekCounts(val days: Int = 0, val counts: Map<String, Int> = emptyMap()) {

    /** True when the week counted anything. A week with no count sends no `week_summary`. */
    fun hasCounts(): Boolean = counts.values.any { it > 0 }
}

/**
 * What the phone keeps for the usage counts.
 *
 * @property install the day (UTC) the `install` event was queued. It stays when the user turns the counts off, so a
 *   later switch-on counts no second install.
 * @property month the last month that queued `active_month`. It also stays.
 * @property weeks the counts of each ISO week that is not sent yet.
 * @property queue the events that wait for the sender, oldest first, at most [UsageTables.MAX_QUEUE].
 * @property exitsSeen the time (ms since 1970) of the newest app exit that was looked at, so the next start counts
 *   only newer crashes and ANRs. Null until the first look. It also stays.
 * @property aaResolution the `aa_resolution` of the last Android Auto session, for `active_month`. It also stays.
 * @property crashWeek the ISO week of the last `crash` event that entered the queue. It also stays.
 * @property crashEvents how many `crash` events entered the queue in [crashWeek], at most [UsageTables.MAX_CRASHES].
 * @property cars the facts of each car for each month that has no `car_month` events yet: by month, then by
 *   [UsageCars.storedKey] of `CarCodes.key`. The key stays on the phone; no event holds it.
 * @property carsQueued the last month whose `car_month` events entered the queue. No car facts are kept for it or an
 *   earlier month, so a car session across the end of a month cannot add a second event. It also stays.
 */
internal data class UsageState(
    val install: String? = null,
    val month: String? = null,
    val weeks: Map<String, WeekCounts> = emptyMap(),
    val queue: List<UsageEvent> = emptyList(),
    val exitsSeen: Long? = null,
    val aaResolution: String? = null,
    val crashWeek: String? = null,
    val crashEvents: Int = 0,
    val cars: Map<String, Map<String, CarMonth>> = emptyMap(),
    val carsQueued: String? = null,
)

/**
 * `filesDir/usage.json`. A write goes to a temp file first, forces it to the disk, and then replaces the file with a
 * rename. So a crash or a power loss in the middle leaves the old file whole, and never an empty file that would
 * count a second install. A read takes each part with care: a part that is missing or broken, or an
 * event that [checked] drops (one from an older version, say), is left out.
 */
internal class UsageStore(private val file: File) {

    fun read(): UsageState {
        val json = try {
            if (!file.isFile) return UsageState()
            JSONObject(file.readText())
        } catch (e: IOException) {
            return UsageState()
        } catch (e: JSONException) {
            return UsageState()
        }
        val crashWeek = json.optString("crashWeek").takeIf { UsagePatterns.WEEK.matches(it) }
        val crashEvents = (json.opt("crashEvents") as? Int ?: 0).coerceIn(0, UsageTables.MAX_CRASHES)
        return UsageState(
            install = json.optString("install").takeIf { UsagePatterns.DAY.matches(it) },
            month = json.optString("month").takeIf { UsagePatterns.MONTH.matches(it) },
            weeks = readWeeks(json.optJSONObject("weeks")),
            queue = readQueue(json.optJSONArray("queue")),
            exitsSeen = (json.opt("exitsSeen") as? Number)?.toLong()?.takeIf { it >= 0 },
            aaResolution = json.optString("aaResolution").takeIf { it in UsageFacts.AA_RESOLUTIONS },
            crashWeek = crashWeek,
            crashEvents = if (crashWeek == null) 0 else crashEvents,
            cars = readCars(json.optJSONObject("cars")),
            carsQueued = json.optString("carsQueued").takeIf { UsagePatterns.MONTH.matches(it) },
        )
    }

    /** Writes [state]. Throws [IOException] when the file cannot be written; the old file then stays. */
    fun write(state: UsageState) {
        val json = JSONObject()
        state.install?.let { json.put("install", it) }
        state.month?.let { json.put("month", it) }
        state.exitsSeen?.let { json.put("exitsSeen", it) }
        state.aaResolution?.let { json.put("aaResolution", it) }
        state.carsQueued?.let { json.put("carsQueued", it) }
        state.crashWeek?.let {
            json.put("crashWeek", it)
            json.put("crashEvents", state.crashEvents)
        }
        json.put("weeks", JSONObject().apply {
            state.weeks.forEach { (week, w) ->
                put(week, JSONObject().apply {
                    put("days", w.days)
                    w.counts.forEach { (k, v) -> put(k, v) }
                })
            }
        })
        json.put("cars", JSONObject().apply {
            state.cars.forEach { (month, cars) ->
                put(month, JSONObject().apply {
                    cars.forEach { (key, c) ->
                        put(key, JSONObject().apply {
                            put("facts", JSONObject(c.facts))
                            put("sessions", c.sessions)
                            put("cable", c.cable)
                            put("wireless", c.wireless)
                            put("result", c.result.prop)
                            put("screen", c.screen)
                            put("portrait", c.portrait)
                        })
                    }
                })
            }
        })
        json.put("queue", JSONArray().apply {
            state.queue.forEach { e ->
                put(JSONObject().apply {
                    put("eventName", e.name)
                    put("props", JSONObject(e.props))
                    put("systemProps", JSONObject(e.system))
                })
            }
        })
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temp).use { out ->
            out.write(json.toString().toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun readWeeks(json: JSONObject?): Map<String, WeekCounts> {
        json ?: return emptyMap()
        val known = WeekCount.entries.associateBy { it.prop }
        val weeks = sortedMapOf<String, WeekCounts>()
        for (week in json.keys()) {
            val o = json.optJSONObject(week) ?: continue
            if (!UsagePatterns.WEEK.matches(week)) continue
            val days = (o.opt("days") as? Int)?.and(0x7F) ?: 0
            val counts = linkedMapOf<String, Int>()
            for (key in o.keys()) {
                val count = known[key] ?: continue
                val value = o.opt(key) as? Int ?: continue
                if (value > 0) counts[key] = value.coerceAtMost(count.max)
            }
            weeks[week] = WeekCounts(days, counts)
        }
        return weeks
    }

    /**
     * The cars of each month. A car with a missing or broken part is left out, and so is a month that is not one. A
     * file of an older version keeps a car by its raw `CarCodes.key`; that key becomes [UsageCars.storedKey] here.
     */
    private fun readCars(json: JSONObject?): Map<String, Map<String, CarMonth>> {
        json ?: return emptyMap()
        val months = sortedMapOf<String, Map<String, CarMonth>>()
        for (month in json.keys()) {
            if (!UsagePatterns.MONTH.matches(month)) continue
            val o = json.optJSONObject(month) ?: continue
            val cars = linkedMapOf<String, CarMonth>()
            for (key in o.keys()) {
                if (key.isEmpty() || cars.size >= UsageCars.MAX_KEPT) continue
                readCar(o.optJSONObject(key))?.let { cars.putIfAbsent(UsageCars.storedKey(key), it) }
            }
            if (cars.isNotEmpty()) months[month] = cars
        }
        return months
    }

    private fun readCar(o: JSONObject?): CarMonth? {
        o ?: return null
        val rules = UsageTables.EVENTS.getValue(UsageTables.CAR_MONTH)
        val factsJson = o.optJSONObject("facts") ?: return null
        val facts = linkedMapOf<String, String>()
        for (prop in UsageTables.CAR_FACTS) {
            val value = factsJson.opt(prop) as? String ?: return null
            if (!rules.getValue(prop).accepts(value)) return null
            facts[prop] = value
        }
        val sessions = (o.opt("sessions") as? Int)?.takeIf { it >= 1 } ?: return null
        val result = CarResult.entries.firstOrNull { it.prop == o.opt("result") } ?: return null
        val screen = (o.opt("screen") as? String)?.takeIf { UsageTables.CAR_SCREENS.accepts(it) } ?: return null
        return CarMonth(
            facts = facts,
            sessions = sessions.coerceAtMost(UsageCars.MAX_SESSIONS),
            cable = o.opt("cable") as? Boolean ?: return null,
            wireless = o.opt("wireless") as? Boolean ?: return null,
            result = result,
            screen = screen,
            portrait = o.opt("portrait") as? Boolean ?: return null,
        )
    }

    private fun readQueue(json: JSONArray?): List<UsageEvent> {
        json ?: return emptyList()
        val queue = ArrayList<UsageEvent>()
        for (i in 0 until json.length()) {
            val o = json.optJSONObject(i) ?: continue
            val name = o.opt("eventName") as? String ?: continue
            val props = o.optJSONObject("props")?.let(::values) ?: continue
            val system = o.optJSONObject("systemProps")?.let(::values) ?: continue
            checked(UsageEvent(name, props, system))?.let(queue::add)
        }
        return queue.takeLast(UsageTables.MAX_QUEUE)
    }

    private fun values(json: JSONObject): Map<String, Any> =
        json.keys().asSequence().associateWith { json.get(it) }
}
