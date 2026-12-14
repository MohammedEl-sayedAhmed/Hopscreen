package io.github.mohammedelsayedahmed.hopscreen.usage

import io.github.mohammedelsayedahmed.hopscreen.car.CarCodes
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionPhase
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset

/** `car_month` (#169): the car facts on the phone, their values, and the events of an ended month. */
class UsageCarsTest {

    @get:org.junit.Rule
    val folder = TemporaryFolder()

    private val file: File get() = File(folder.root, "usage.json")

    private var allowed = true

    private fun engine() = UsageEngine(UsageStore(file)) { allowed }

    private fun at(text: String): Instant = Instant.parse(text)

    @After
    fun reset() {
        Usage.use(null)
    }

    // --- the values ---

    /** The test car of 2026-12-04 (a Geely Emgrand): its codes as in KnownCars. Its ID is made up. */
    private val testCar = CarCodes.of("003", "2CC", "107", null, "000000X00000001")

    private fun qd(platformVersion: String? = "", version: String? = "2.0", width: Int = 1760, height: Int = 720) =
        CarReport(CarProtocol.QDLINK, platformVersion = platformVersion, version = version, width = width, height = height)

    private fun carbit(brand: String?, model: String?, huName: String? = null) =
        CarReport(CarProtocol.CARBITLINK, brand = brand, model = model, huName = huName)

    private fun carbitCodes(brand: String, model: String, huid: String = "HU0001") =
        CarCodes.of(null, null, null, "$brand $model", huid)

    @Test
    fun `a QDLink car sends its codes, the make and project from KnownCars and the car software version`() {
        assertEquals(
            mapOf(
                "protocol" to "qdlink", "make" to "geely", "maker_code" to "003", "type_code" to "2CC",
                "hu_code" to "107", "project" to "SS11", "brand_text" to "none", "model_text" to "none",
                "hu_name" to "none", "car_sw" to "2.0",
            ),
            UsageCars.facts(testCar, qd()),
        )
    }

    @Test
    fun `car_sw is PlatformVersion, else Version, and a long number becomes other`() {
        assertEquals("3.1.2", UsageCars.facts(testCar, qd(platformVersion = "3.1.2"))["car_sw"])
        assertEquals("2.0", UsageCars.facts(testCar, qd(platformVersion = " "))["car_sw"])
        assertEquals("none", UsageCars.facts(testCar, qd(platformVersion = "", version = ""))["car_sw"])
        assertEquals("other", UsageCars.facts(testCar, qd(platformVersion = "V2.123456"))["car_sw"])
    }

    @Test
    fun `an unknown QDLink maker code is make other, and a bad code is none`() {
        val codes = CarCodes.of("0FF", "7F3A9C21D4", "", null, null)
        val facts = UsageCars.facts(codes, qd())
        assertEquals("other", facts["make"])
        assertEquals("0FF", facts["maker_code"])
        assertEquals("none", facts["type_code"])
        assertEquals("none", facts["hu_code"])
        assertEquals("none", facts["project"])
    }

    @Test
    fun `a CarbitLink sample with a plain brand and model passes`() {
        val facts = UsageCars.facts(carbitCodes("Chery", "Tiggo 8 Pro"), carbit("Chery", "Tiggo 8 Pro", "CarPlay HU 2"))
        assertEquals(
            mapOf(
                "protocol" to "carbitlink", "make" to "chery", "maker_code" to "none", "type_code" to "none",
                "hu_code" to "none", "project" to "none", "brand_text" to "CHERY", "model_text" to "TIGGO 8 PRO",
                "hu_name" to "CARPLAY HU 2", "car_sw" to "none",
            ),
            facts,
        )
        assertNotNull(checked(UsageEvent(UsageTables.CAR_MONTH, car(facts).props("2026-11"), UsageSamples.system)))
    }

    @Test
    fun `a CarbitLink text with a run of 5 digits or in another script gives other`() {
        val digits = UsageCars.facts(carbitCodes("Chery", "LVTDB12345"), carbit("Chery", "LVTDB12345", "HU 98765"))
        assertEquals("CHERY", digits["brand_text"])
        assertEquals("other", digits["model_text"])
        assertEquals("other", digits["hu_name"])

        val script = UsageCars.facts(carbitCodes("奇瑞", "瑞虎8"), carbit("奇瑞", "瑞虎8", "شاشة"))
        assertEquals("other", script["brand_text"])
        assertEquals("other", script["model_text"])
        assertEquals("other", script["hu_name"])
        assertEquals("other", script["make"])

        val empty = UsageCars.facts(carbitCodes("", ""), carbit("", " ", null))
        assertEquals(listOf("none", "none", "none"), listOf(empty["brand_text"], empty["model_text"], empty["hu_name"]))
    }

    @Test
    fun `a CarbitLink brand gives the make when it names one of the list`() {
        assertEquals("geely", UsageCars.facts(carbitCodes("GEELY", "X"), carbit("GEELY", "X"))["make"])
        assertEquals("chery", UsageCars.facts(carbitCodes("CAQC", "X"), carbit("CAQC", "X"))["make"])
        assertEquals("dongfeng-forthing", UsageCars.make("Dongfeng  Forthing"))
        assertEquals("jetour", UsageCars.make("Jetour"))
        assertEquals("other", UsageCars.make("Geely Auto"))
        assertEquals("other", UsageCars.make(null))
    }

    @Test
    fun `the screen is long side first, and portrait when higher than wide`() {
        assertEquals("1920x720", UsageCars.screen(1920, 720))
        assertEquals("1024x600", UsageCars.screen(600, 1024))
        assertEquals("other", UsageCars.screen(1760, 720))
        assertEquals("none", UsageCars.screen(0, 720))
        val c = UsageCars.withScreen(car(UsageCars.facts(testCar, qd())), 768 to 1024)
        assertEquals("other", c.screen)
        assertTrue(c.portrait)
    }

    @Test
    fun `sessions go as a range`() {
        assertEquals(listOf("1", "2-5", "2-5", "6-20", "6-20", "21+"), listOf(1, 2, 5, 6, 20, 21).map(UsageCars::sessions))
    }

    @Test
    fun `the table row gives the make and the project base`() {
        val c = UsageCars.fromTable(car(UsageCars.facts(testCar, qd())), "Geely", "SS11-A1")
        assertEquals("geely", c.facts["make"])
        assertEquals("SS11", c.facts["project"])
        val unknown = CarCodes.of("0FF", "1AB", "107", null, null)
        val row = UsageCars.fromTable(car(UsageCars.facts(unknown, qd())), "Leapmotor", "C10_i_L")
        assertEquals("leapmotor", row.facts["make"])
        assertEquals("C10", row.facts["project"])
        val kept = UsageCars.fromTable(c, null, " ")
        assertEquals(c, kept)
    }

    @Test
    fun `a table row value that becomes other or none keeps the known make and project`() {
        val known = car(UsageCars.facts(testCar, qd()))
        // A factory text outside the list, and a project such as 待定 ("to be decided").
        val row = UsageCars.fromTable(known, "Geely Auto Group", "待定")
        assertEquals("geely", row.facts["make"])
        assertEquals("SS11", row.facts["project"])

        // With no real value in the list, the row's value goes in.
        val unknown = car(UsageCars.facts(CarCodes.of("0FF", "1AB", "107", null, null), qd()))
        val other = UsageCars.fromTable(unknown, "Geely Auto Group", "待定")
        assertEquals("other", other.facts["make"])
        assertEquals("none", other.facts["project"])
    }

    private fun car(facts: Map<String, String>, sessions: Int = 1, result: CarResult = CarResult.PICTURE) =
        CarMonth(facts, sessions, true, false, result, "1920x720", false)

    // --- the engine ---

    /** A car with its own key, through the engine, with [sessions] sessions in November 2026. */
    private fun keep(e: UsageEngine, key: String, sessions: Int, result: CarResult = CarResult.STREAMED) {
        val facts = UsageCars.facts(testCar, qd())
        repeat(sessions) {
            e.updateCar(at("2026-11-10T08:00:00Z"), key) { old ->
                UsageCars.said(old, facts, again = false, link = CarLink.CABLE, result = result, screen = 1920 to 720)
            }
        }
    }

    @Test
    fun `the sixth car of one month gets no event`() {
        val e = engine()
        e.tick(at("2026-11-01T00:00:20Z"), UsageSamples.system, null)
        // Six cars, each with its own number of sessions; the car with 1 session is the sixth.
        listOf("A" to 3, "B" to 1, "C" to 7, "D" to 2, "E" to 25, "F" to 4).forEach { (key, n) -> keep(e, key, n) }
        assertEquals(6, e.state.cars.getValue("2026-11").size)

        e.tick(at("2026-12-01T06:00:00Z"), UsageSamples.system, null)

        val cars = e.state.queue.filter { it.name == UsageTables.CAR_MONTH }
        assertEquals(5, cars.size)
        assertEquals(listOf("21+", "6-20", "2-5", "2-5", "2-5"), cars.map { it.props["sessions"] })
        assertTrue(cars.all { it.props["month"] == "2026-11" })
        assertTrue("the month's car facts go with the events", e.state.cars.isEmpty())
    }

    @Test
    fun `cars with as many sessions go by the better result`() {
        val e = engine()
        keep(e, "A", 2, CarResult.FAILED)
        keep(e, "B", 2, CarResult.PICTURE)
        val events = UsageCars.events("2026-11", e.state.cars.getValue("2026-11"), UsageSamples.system)
        assertEquals(listOf("picture", "failed"), events.map { it.props["result"] })
    }

    @Test
    fun `a car gets its event only after the month ended, once`() {
        val e = engine()
        e.tick(at("2026-11-01T00:00:20Z"), UsageSamples.system, null)
        keep(e, "A", 1)
        e.tick(at("2026-11-30T23:59:00Z"), UsageSamples.system, null)
        assertTrue(e.state.queue.none { it.name == UsageTables.CAR_MONTH })

        e.tick(at("2026-12-02T10:00:00Z"), UsageSamples.system, null)
        e.tick(at("2026-12-03T10:00:00Z"), UsageSamples.system, null)
        assertEquals(1, e.state.queue.count { it.name == UsageTables.CAR_MONTH })
    }

    @Test
    fun `a month with no car sends no car_month`() {
        val e = engine()
        e.tick(at("2026-11-01T00:00:20Z"), UsageSamples.system, null)
        e.tick(at("2026-12-02T10:00:00Z"), UsageSamples.system, null)
        assertTrue(e.state.queue.none { it.name == UsageTables.CAR_MONTH })
    }

    @Test
    fun `nothing is kept while the counts are not allowed, and the switch off deletes the car facts`() {
        allowed = false
        val e = engine()
        keep(e, "A", 1)
        assertTrue(e.state.cars.isEmpty())
        assertFalse(file.exists())

        allowed = true
        keep(e, "A", 1)
        assertEquals(1, e.state.cars.size)
        e.forget()
        assertTrue(e.state.cars.isEmpty())
        assertTrue(UsageStore(file).read().cars.isEmpty())
    }

    @Test
    fun `the phone keeps at most 20 cars in a month`() {
        val e = engine()
        (1..25).forEach { keep(e, "car$it", 1) }
        assertEquals(UsageCars.MAX_KEPT, e.state.cars.getValue("2026-11").size)
    }

    @Test
    fun `usage json keeps the car facts and leaves a broken car out`() {
        val e = engine()
        keep(e, "003/2CC/107#abcdef012345", 3, CarResult.PICTURE)
        val kept = e.state.cars
        assertEquals(kept, UsageStore(file).read().cars)

        val json = org.json.JSONObject(file.readText())
        val cars = json.getJSONObject("cars").getJSONObject("2026-11")
        val stored = UsageCars.storedKey("003/2CC/107#abcdef012345")
        cars.put("bad", org.json.JSONObject(cars.getJSONObject(stored).toString()).apply {
            getJSONObject("facts").put("brand_text", "LSV12345")
        })
        json.getJSONObject("cars").put("2026-13", cars)
        file.writeText(json.toString())
        assertEquals(kept, UsageStore(file).read().cars)
    }

    @Test
    fun `a car gets one event a month also when the app starts again after the tick`() {
        val e = engine()
        e.tick(at("2026-11-01T00:00:20Z"), UsageSamples.system, null)
        keep(e, "A", 2)
        e.tick(at("2026-12-01T06:00:00Z"), UsageSamples.system, null)
        assertEquals(1, e.state.queue.count { it.name == UsageTables.CAR_MONTH })

        // A new start reads the same file: the month is done, and a late change of it is not kept.
        val again = engine()
        keep(again, "A", 1)
        again.tick(at("2026-12-02T06:00:00Z"), UsageSamples.system, null)
        assertEquals(1, again.state.queue.count { it.name == UsageTables.CAR_MONTH })
        assertTrue(again.state.cars.isEmpty())
        assertEquals("2026-11", UsageStore(file).read().carsQueued)
    }

    @Test
    fun `a file with a raw key still loads, and the key becomes its hash`() {
        val e = engine()
        keep(e, "003/2CC/107#abcdef012345", 1)
        val json = org.json.JSONObject(file.readText())
        val cars = json.getJSONObject("cars").getJSONObject("2026-11")
        val stored = UsageCars.storedKey("003/2CC/107#abcdef012345")
        cars.put("003/2CC/107#abcdef012345", cars.remove(stored))
        file.writeText(json.toString())

        val read = UsageStore(file).read().cars.getValue("2026-11")
        assertEquals(setOf(stored), read.keys)
        // The same car goes on in the same record.
        val next = engine()
        keep(next, "003/2CC/107#abcdef012345", 1)
        assertEquals(2, next.state.cars.getValue("2026-11").getValue(stored).sessions)
    }

    // --- the sessions, through Usage on its thread ---

    private val cable = ConnectionSnapshot(link = CarLink.CABLE, phase = ConnectionPhase.ATTACHED)

    private fun change(s: ConnectionSnapshot) = Usage.onConnection(s)

    /** The one car record of this month. */
    private fun only(e: UsageEngine): CarMonth = e.state.cars.values.single().values.single()

    @Test
    fun `result picture needs carShowsPicture`() {
        val e = engine()
        Usage.use(e)

        // A session that streams with no proof of the picture.
        change(cable)
        Usage.carSaid(testCar, qd())
        change(cable.copy(phase = ConnectionPhase.STREAMING))
        change(ConnectionSnapshot())
        Usage.awaitIdle()
        assertEquals(CarResult.STREAMED, only(e).result)

        // The next session proves it.
        change(cable)
        Usage.carSaid(testCar, qd())
        change(cable.copy(phase = ConnectionPhase.STREAMING))
        change(cable.copy(phase = ConnectionPhase.STREAMING, carShowsPicture = true))
        change(ConnectionSnapshot())
        Usage.awaitIdle()
        assertEquals(CarResult.PICTURE, only(e).result)
        assertEquals(2, only(e).sessions)
    }

    @Test
    fun `a session with no streaming phase is failed, and the best result stays`() {
        val e = engine()
        Usage.use(e)
        change(cable)
        Usage.carSaid(testCar, qd())
        change(ConnectionSnapshot())
        Usage.awaitIdle()
        assertEquals(CarResult.FAILED, only(e).result)

        change(cable)
        Usage.carSaid(testCar, qd())
        change(cable.copy(phase = ConnectionPhase.STREAMING, carShowsPicture = true))
        change(ConnectionSnapshot())
        change(cable)
        Usage.carSaid(testCar, qd())
        change(ConnectionSnapshot())
        Usage.awaitIdle()
        assertEquals(CarResult.PICTURE, only(e).result)
        assertEquals("2-5", only(e).props("2026-11")["sessions"])
    }

    @Test
    fun `a car that says who it is again in one session counts one session, and a later link adds its flag`() {
        val e = engine()
        Usage.use(e)
        change(ConnectionSnapshot(link = CarLink.WIRELESS))
        Usage.carSaid(carbitCodes("Chery", "Tiggo"), carbit("Chery", "Tiggo"))
        // The cable takes over in the same session; the car says who it is again.
        change(cable)
        Usage.carSaid(carbitCodes("Chery", "Tiggo"), carbit("Chery", "Tiggo"))
        change(ConnectionSnapshot())
        Usage.awaitIdle()
        val c = only(e)
        assertEquals(1, c.sessions)
        assertTrue(c.cable)
        assertTrue(c.wireless)
    }

    @Test
    fun `a car that speaks outside a session is not counted`() {
        val e = engine()
        Usage.use(e)
        Usage.carSaid(testCar, qd())
        Usage.awaitIdle()
        assertTrue(e.state.cars.isEmpty())
    }

    @Test
    fun `the first screen size of a session counts, and the table row comes after the car`() {
        val e = engine()
        Usage.use(e)
        change(cable)
        Usage.carScreen(1920, 720)
        Usage.carSaid(carbitCodes("Chery", "Tiggo"), carbit("Chery", "Tiggo"))
        Usage.carScreen(1280, 720)
        Usage.awaitIdle()
        assertEquals("1920x720", only(e).screen)

        // QDLink: CAR_INFO gives the size as the car gives it; the capture size after it does not count.
        change(ConnectionSnapshot())
        change(cable)
        Usage.carSaid(testCar, qd(width = 720, height = 1280))
        Usage.carScreen(1280, 720)
        Usage.carTable(testCar.key, "GEELY", "SS11-B2")
        Usage.awaitIdle()
        val qdCar = e.state.cars.values.single().getValue(UsageCars.storedKey(testCar.key))
        assertEquals("1280x720", qdCar.screen)
        assertTrue(qdCar.portrait)
        assertEquals("geely", qdCar.facts["make"])
        assertEquals("SS11", qdCar.facts["project"])
    }

    @Test
    fun `a car with very long codes is kept by a short key, and no key goes into the event`() {
        val e = engine()
        Usage.use(e)
        // A QDLink frame can be 4 MB; here each code is 100 000 characters.
        val long = CarCodes.of("0".repeat(100_000), "A".repeat(100_000), "1".repeat(100_000), null, "000000X00000002")
        change(cable)
        Usage.carSaid(long, qd())
        change(ConnectionSnapshot())
        Usage.awaitIdle()

        val stored = e.state.cars.values.single().keys.single()
        assertEquals(64, stored.length)
        assertEquals(UsageCars.storedKey(long.key), stored)
        assertTrue("usage.json stays small", file.length() < 4_000)

        val month = YearMonth.from(Instant.now().atOffset(ZoneOffset.UTC))
        e.tick(month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC), UsageSamples.system, null)
        val event = e.state.queue.single { it.name == UsageTables.CAR_MONTH }
        assertEquals(listOf("none", "none", "none"), listOf(event.props["maker_code"], event.props["type_code"], event.props["hu_code"]))
        val body = String(UsageSender(UsageSamples.APP_KEY, { _, _ -> Answer(200) }).body(listOf(event), Instant.now()))
        listOf(stored, long.idHash!!, "0".repeat(20), "A".repeat(20), "1".repeat(20)).forEach {
            assertFalse("$it in the event", body.contains(it, ignoreCase = true))
        }
    }

    /** The time that [Usage] reads, set by the test. */
    private var wall = Instant.parse("2026-11-30T23:58:00Z")

    @Test
    fun `a session across the end of a month gives its later result to the month in which the car spoke`() {
        val e = engine()
        Usage.use(e, system = { UsageSamples.system }, wallClock = { wall })
        change(cable)
        wall = at("2026-11-30T23:59:00Z")
        Usage.carSaid(testCar, qd())
        change(cable.copy(phase = ConnectionPhase.STREAMING))
        wall = at("2026-12-01T00:01:00Z")
        change(cable.copy(phase = ConnectionPhase.STREAMING, carShowsPicture = true))
        // The car says who it is again in the same session: still the old month, and still one session.
        Usage.carSaid(testCar, qd())
        wall = at("2026-12-01T00:05:00Z")
        // The end of the session ticks, and queues November.
        change(ConnectionSnapshot())
        Usage.awaitIdle()

        val events = e.state.queue.filter { it.name == UsageTables.CAR_MONTH }
        assertEquals(1, events.size)
        assertEquals("2026-11", events.single().props["month"])
        assertEquals("picture", events.single().props["result"])
        assertEquals("1", events.single().props["sessions"])
        assertTrue("no record in December for this session", e.state.cars.isEmpty())
    }

    @Test
    fun `a month that was queued in the middle of a session is not sent twice or changed`() {
        val e = engine()
        Usage.use(e, system = { UsageSamples.system }, wallClock = { wall })
        change(cable)
        wall = at("2026-11-30T23:59:00Z")
        Usage.carSaid(testCar, qd())
        Usage.awaitIdle()
        // A tick in the session after midnight (the first tick of a new start, say) queues November.
        e.tick(at("2026-12-01T00:00:30Z"), UsageSamples.system, null)
        val queued = e.state.queue.single { it.name == UsageTables.CAR_MONTH }
        assertEquals("failed", queued.props["result"])

        wall = at("2026-12-01T00:01:00Z")
        change(cable.copy(phase = ConnectionPhase.STREAMING, carShowsPicture = true))
        Usage.carSaid(testCar, qd())
        Usage.carTable(testCar.key, "Geely", "SS11-A1")
        wall = at("2026-12-01T00:05:00Z")
        change(ConnectionSnapshot())
        Usage.awaitIdle()

        assertEquals(listOf(queued), e.state.queue.filter { it.name == UsageTables.CAR_MONTH })
        assertTrue(e.state.cars.isEmpty())
    }

    @Test
    fun `the car's IDs, its own name and the key hash never appear in an event`() {
        val e = engine()
        Usage.use(e)
        val huid = "HUID7F3A9C21D4E5"
        val carUuid = "LGBH52E05MY123456"
        val qdCodes = CarCodes.of("003", "2CC", "107", "MYOWNCARNAME", carUuid)
        val cbCodes = CarCodes.of(null, null, null, "Chery Tiggo", huid)
        change(cable)
        Usage.carSaid(qdCodes, qd())
        change(ConnectionSnapshot())
        change(ConnectionSnapshot(link = CarLink.WIRELESS))
        Usage.carSaid(cbCodes, carbit("Chery", "Tiggo", "HU 2"))
        change(ConnectionSnapshot())
        Usage.awaitIdle()
        val month = YearMonth.from(Instant.now().atOffset(ZoneOffset.UTC))
        e.tick(month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC), UsageSamples.system, null)

        val events = e.state.queue.filter { it.name == UsageTables.CAR_MONTH }
        assertEquals(2, events.size)
        val body = String(UsageSender(UsageSamples.APP_KEY, { _, _ -> Answer(200) }).body(events, Instant.now()))
        val secrets = listOf(
            huid, carUuid, "MYOWNCARNAME", qdCodes.key, cbCodes.key, qdCodes.idHash!!, cbCodes.idHash!!,
            UsageCars.storedKey(qdCodes.key), UsageCars.storedKey(cbCodes.key),
            qdCodes.ownName!!, "CHERY TIGGO",
        )
        secrets.forEach { assertFalse("$it in an event", body.contains(it, ignoreCase = true)) }
        // The values that are sent are there.
        assertTrue(body.contains("\"hu_name\":\"HU 2\""))
        assertTrue(body.contains("\"maker_code\":\"003\""))
    }
}
